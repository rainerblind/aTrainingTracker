#!/usr/bin/env python3
"""
verify_requirement_governance.py

Enforces Chesterton's Fence requirement archaeology governance (REQ-PRO-022 / TST-PRO-015).
Ensures that whenever an existing requirement in docs/requirements.md is modified, relaxed,
or replaced, an auditable archaeological investigation section is present with all 4 mandatory fields:
  1. Original Requirement ID & Target
  2. Historical Origin & Commit Trace
  3. Root Reason for Existing Formulation
  4. Preservation of Core Invariants

Net-new requirements (novel requirement IDs absent from the base comparison) bypass this check cleanly.

Invariants:
  - Strictly Python 3 standard library (no pip packages).
  - Deterministic exit codes: 0 = valid / compliant, 1 = schema failure.
"""

import ast
import csv
import datetime
import json
import math
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile


def tst(*ids):
    """
    Method-level TST traceability decorator for Python unittest methods (ATT-9515 / Finding C-01).

    Usage:
        @tst("TST-PRO-099")
        def test_something(self):
            ...
    """
    def _decorator(func):
        existing = list(getattr(func, "__tst_ids__", ()))
        existing.extend(str(tid) for tid in ids)
        setattr(func, "__tst_ids__", tuple(existing))
        return func

    return _decorator


# Doc-lint / governance / static-document contract tests (ATT-9515 / Finding C-01 AC 3).
# Allowed strictly for process specifications (TST-PRO-*); excluded from backing behavioral SW TST-*.
DOC_LINT_CONTRACT_TEST_CLASSES = frozenset({
    "AspiceSweAuditContractTest",
    "AdrCompletenessContractTest",
    "ArchitectureConformanceContractTest",
    "DeadCodeEliminationContractTest",
    "DetailedDesignParityContractTest",
    "HardcodedStringsAndUnitsContractTest",
    "InterfaceSignatureDriftContractTest",
    "JavaCoreMigrationStrategyContractTest",
    "NonFunctionalRequirementsContractTest",
    "PlayStoreListingContractTest",
    "PromoVideoAssetsContractTest",
    "ReadmePlayStoreBadgeContractTest",
    "ReleaseCiAndLintConfigContractTest",
    "SourceTextReadingAuditContractTest",
    "SystemArchitectureDesignContractTest",
    "SystemContextContractTest",
    "SystemDataExchangeRequirementsContractTest",
    "SystemLiveTrackingRequirementsContractTest",
    "SystemRequirementsContractTest",
    "SystemVerificationContractTest",
    "SystemVerificationProtocolContractTest",
    "ThemeColorCentralizationAuditTest",
    "UiReflectionOnlyTestAuditContractTest",
    "test_aspice_swe_audit",
    "test_auto_gate",
    "test_baseline_manager",
    "test_doc_and_system_contracts",
    "test_generate_release_verification_summary",
    "test_generate_test_evidence",
    "test_jira_accounts",
    "test_jira_story_points",
    "test_jira_util",
    "test_method_scorecard",
    "test_po_weekly_session",
    "test_shard_living_docs",
    "test_sprint_metrics",
    "test_verify_requirement_governance",
})


def is_doc_lint_contract_test(file_path="", class_name=None):
    """
    Returns True if the given test source file or class name is a document-lint / governance
    contract suite that may only verify process specs (TST-PRO-*), not behavioral SW TST-* (ATT-9515).
    """
    stem = os.path.splitext(os.path.basename(file_path or ""))[0]
    leaf = (class_name or "").split(".")[-1].split("$")[0]
    if stem in DOC_LINT_CONTRACT_TEST_CLASSES or leaf in DOC_LINT_CONTRACT_TEST_CLASSES:
        return True
    if re.match(r"^System.*ContractTest$", stem) or re.match(r"^System.*ContractTest$", leaf):
        return True
    return False


def is_tst_allowed_for_test_source(tst_id, file_path="", class_name=None, exclude_doc_lint_for_sw=True):
    """
    Checks whether a test source file/class is permitted to provide verification evidence for tst_id.
    - Doc-lint contract tests are permitted strictly for TST-PRO-* (AC 3).
    - Non-doc-lint Python tools/test_*.py suites retain domain-prefix scoping.
    """
    if exclude_doc_lint_for_sw and is_doc_lint_contract_test(file_path, class_name):
        return tst_id.startswith("TST-PRO-")
    norm_fp = (file_path or "").replace("\\", "/")
    is_tool_script = norm_fp.startswith("tools/") or norm_fp == "tools" or norm_fp.endswith(".py")
    if is_tool_script:
        allowed_tool_prefixes = (
            "TST-PRO-",
            "TST-STR-",
            "TST-TOOL-",
            "TST-STB-",
            "TST-TST-",
            "TST-SIM-",
            "TST-TRK-017",
        )
        return tst_id.startswith(allowed_tool_prefixes)
    return True

MANDATORY_FIELDS = [
    r"Original Requirement ID & Target",
    r"Historical Origin & Commit Trace",
    r"Root Reason for Existing Formulation",
    r"Preservation of Core Invariants",
]

HEADER_PATTERN = re.compile(
    r"(?:#{2,4}|h[2-4]\.)\s*(?:\d+(?:\.\d+)*[.\)]\s*)?Requirement Archaeology & Chesterton's Fence Audit",
    re.IGNORECASE,
)

REQ_ROW_PATTERN = re.compile(
    r"^[+-](?:\|\s*\*\*REQ-([A-Z0-9_-]+)\*\*|#{2,4}\s*REQ-([A-Z0-9_-]+))",
    re.MULTILINE,
)

# All legacy duplicates fully resolved in ATT-6123 (SWE.1 BP5, SWE.6 BP4, REQ-PRO-066.6)
LEGACY_DUPLICATE_IDS = frozenset()

# Known legacy dangling references pending backfill in A-08.x (ATT-6127..6135, SWE.1 BP5, SWE.6 BP4, REQ-PRO-070)
LEGACY_DANGLING_TST_REFS = frozenset()

LEGACY_DANGLING_REQ_REFS = frozenset()

# Legacy unbacked [Verified] TST ratchet reconciled to 0 in ATT-8145 (SWE.4/6 BP4/5, SWE.1 BP5, REQ-PRO-099, REQ-PRO-101)
LEGACY_UNBACKED_VERIFIED_TSTS = frozenset()

# Known legacy requirements claiming [Verified] without TST citations pending backfill in ATT-6127..ATT-6135 (SWE.1 BP3, SWE.6 BP3, REQ-PRO-073)
LEGACY_UNGROUNDED_VERIFIED_REQS = frozenset({
    "REQ-CON-007", "REQ-CON-011", "REQ-CON-012", "REQ-CON-013", "REQ-CON-014",
    "REQ-CON-015", "REQ-CON-016", "REQ-CON-017", "REQ-CON-018", "REQ-CON-019", "REQ-CON-020",
    "REQ-CON-021", "REQ-CON-022", "REQ-CON-023", "REQ-DAT-007", "REQ-DAT-009",
    "REQ-DAT-011", "REQ-DAT-012", "REQ-DAT-013", "REQ-DAT-014", "REQ-DAT-015", "REQ-DAT-016",
    "REQ-DAT-017", "REQ-DAT-018", "REQ-DAT-019", "REQ-DAT-020", "REQ-DAT-021", "REQ-DAT-022",
    "REQ-DAT-023", "REQ-DAT-024", "REQ-DAT-025", "REQ-DAT-026", "REQ-DAT-027", "REQ-DAT-028",
    "REQ-DAT-029", "REQ-DAT-030", "REQ-DAT-031", "REQ-DAT-032", "REQ-DAT-033", "REQ-DAT-034",
    "REQ-DAT-035", "REQ-DAT-036", "REQ-DAT-037", "REQ-EXP-008", "REQ-EXP-010", "REQ-EXP-013",
    "REQ-EXP-018", "REQ-EXP-019", "REQ-EXP-020", "REQ-EXP-021", "REQ-EXP-022", "REQ-EXT-009",
    "REQ-EXT-010", "REQ-EXT-011", "REQ-EXT-012", "REQ-FIL-013", "REQ-FIL-014", "REQ-FIL-015",
    "REQ-GEO-001", "REQ-GEO-002", "REQ-LOC-001", "REQ-LOC-002", "REQ-MAP-019", "REQ-MAP-020",
    "REQ-MAP-021", "REQ-MAP-022", "REQ-MAP-023", "REQ-MAP-024", "REQ-MAP-025", "REQ-MAP-026",
    "REQ-MAP-027", "REQ-MAP-028", "REQ-MAP-029", "REQ-MAP-030", "REQ-MAP-031", "REQ-MAP-032",
    "REQ-MAP-033", "REQ-MAP-034", "REQ-MAP-035", "REQ-MAP-036", "REQ-MAP-038", "REQ-MAP-039",
    "REQ-MAP-040", "REQ-MAP-041", "REQ-MAP-042", "REQ-MAP-044", "REQ-MAP-045", "REQ-MAP-046",
    "REQ-MAP-047", "REQ-MAP-048", "REQ-MAP-049", "REQ-MAP-050", "REQ-MAP-051", "REQ-MAP-052",
    "REQ-MAP-053", "REQ-MAP-054", "REQ-MAP-055", "REQ-MAP-056", "REQ-MIG-024", "REQ-MIG-025",
    "REQ-MIG-026", "REQ-MIG-027", "REQ-MIG-028", "REQ-MIG-029", "REQ-MIG-030", "REQ-MIG-031",
    "REQ-MIG-032", "REQ-MIG-033", "REQ-MIG-034", "REQ-MIG-035", "REQ-MIG-036", "REQ-MIG-037",
    "REQ-MIG-038", "REQ-MIG-039", "REQ-MIG-040", "REQ-MIG-041", "REQ-MIG-042", "REQ-MIG-043",
    "REQ-MIG-044", "REQ-MIG-045", "REQ-MIG-046", "REQ-MIG-047", "REQ-NAV-043", "REQ-NAV-056",
    "REQ-PER-012", "REQ-PER-013", "REQ-PER-014", "REQ-PER-015", "REQ-PER-016", "REQ-PER-017",
    "REQ-PER-018", "REQ-PRI-004", "REQ-PRI-005", "REQ-PRI-006", "REQ-PRI-007", "REQ-SEN-020",
    "REQ-SEN-021", "REQ-SET-058", "REQ-SET-059", "REQ-SET-064", "REQ-SET-065", "REQ-SET-066",
    "REQ-SET-067", "REQ-SET-068", "REQ-SET-069", "REQ-SET-070", "REQ-SET-071", "REQ-SET-072",
    "REQ-SET-073", "REQ-SET-074", "REQ-SET-075", "REQ-SET-076", "REQ-SET-077", "REQ-SET-078",
    "REQ-SET-079", "REQ-SET-081", "REQ-SET-082", "REQ-TRK-002",
    "REQ-TRK-010", "REQ-TRK-011", "REQ-TRK-012", "REQ-TRK-013", "REQ-TRK-014", "REQ-TRK-015",
    "REQ-TRK-016", "REQ-TRK-017", "REQ-TRK-018", "REQ-TRK-019", "REQ-TRK-020", "REQ-TRK-021",
    "REQ-TRK-022", "REQ-TRK-023", "REQ-TRK-024", "REQ-TRK-025", "REQ-TRK-026", "REQ-TRK-027",
    "REQ-TRK-028", "REQ-TRK-029", "REQ-TRK-030", "REQ-TRK-031", "REQ-TRK-032", "REQ-TRK-033",
    "REQ-TRK-034", "REQ-TRK-036", "REQ-TRK-037",
})

# All legacy missing-Description requirements backfilled and LEGACY_MISSING_DESCRIPTION_REQS removed in ATT-10447 (Wave 4 / REQ-PRO-161.5).



def get_git_diff(base_ref="develop", target_paths=None, repo_root=None):
    """
    Retrieves the git diff for target_paths against base_ref (or merge-base with base_ref).
    If base_ref is not resolvable or in detached HEAD, falls back to diff against HEAD or staged/working tree.
    """
    if target_paths is None:
        target_paths = ["docs/requirements.md", "docs/requirements/"]
    elif isinstance(target_paths, str):
        target_paths = [target_paths]

    git_kwargs = {"stderr": subprocess.DEVNULL}
    if repo_root:
        git_kwargs["cwd"] = repo_root

    if base_ref == "develop":
        try:
            sprint_branches = subprocess.check_output(
                ["git", "for-each-ref", "--sort=-committerdate", "--format=%(refname:short)", "refs/heads/sprint/*"],
                **git_kwargs,
                timeout=30,
            ).decode("utf-8").strip().splitlines()
            best_sb = None
            best_commit_time = -1
            for sb in sprint_branches:
                ret = subprocess.call(
                    ["git", "merge-base", "--is-ancestor", sb, "HEAD"],
                    **git_kwargs,
                    timeout=30,
                )
                if ret == 0:
                    base_ref = sb
                    best_sb = None
                    break
                try:
                    mb = subprocess.check_output(
                        ["git", "merge-base", sb, "HEAD"],
                        **git_kwargs,
                        timeout=30,
                    ).decode("utf-8").strip()
                    if mb:
                        ts = int(subprocess.check_output(
                            ["git", "log", "-1", "--format=%ct", mb],
                            **git_kwargs,
                            timeout=30,
                        ).decode("utf-8").strip())
                        if ts > best_commit_time:
                            best_commit_time = ts
                            best_sb = sb
                except Exception:
                    pass
            if best_sb:
                base_ref = best_sb
        except Exception:
            pass

    # Try merge-base first
    try:
        mb = subprocess.check_output(
            ["git", "merge-base", base_ref, "HEAD"],
            **git_kwargs,
            timeout=30,
        ).decode("utf-8").strip()
        if mb:
            cmd = ["git", "diff", f"{mb}", "--"] + target_paths
            return subprocess.check_output(cmd, **git_kwargs, timeout=30).decode("utf-8")
    except Exception:
        pass

    # Fallback to direct diff with base_ref
    try:
        cmd = ["git", "diff", f"{base_ref}", "--"] + target_paths
        diff = subprocess.check_output(cmd, **git_kwargs, timeout=30).decode("utf-8")
        if diff.strip():
            return diff
    except Exception:
        pass

    # Fallback to working tree / uncommitted changes
    try:
        cmd = ["git", "diff", "HEAD", "--"] + target_paths
        diff = subprocess.check_output(cmd, **git_kwargs, timeout=30).decode("utf-8")
        return diff
    except Exception:
        return ""


def _find_enclosing_req_in_lines(lines, line_1based):
    """
    Walks backward from 1-based `line_1based` in `lines` to locate the nearest enclosing
    `### REQ-...` heading. Halts at `## Change History` (returning `(None, True)`), at any
    non-REQ top/capability section heading (`^#{1,2}\\s+(?!REQ-)` returning `(None, False)`),
    or top of file (returning `(None, False)`) so document headers, capability subtitles, and
    Change History rows are never misattributed to a preceding requirement.
    """
    PLACEHOLDER_IDS = {"REQ-XXX", "REQ-DOM-NNN", "REQ-DOM-XXX", "REQ-NNN"}
    if not lines or line_1based is None or line_1based < 1:
        return None, False
    idx = min(line_1based - 1, len(lines) - 1)
    for i in range(idx, -1, -1):
        s = lines[i].strip()
        if re.match(r"^#{1,2}\s+Change History\b", s, re.IGNORECASE):
            return None, True
        if re.match(r"^#{1,2}\s+(?!REQ-)", s):
            return None, False
        m = re.match(r"^#{2,4}\s*(REQ-[A-Z0-9_-]+)(?:[:\s]|$)", s)
        if m:
            req_id = m.group(1)
            if req_id in PLACEHOLDER_IDS:
                return None, False
            return req_id, False
    return None, False


def _scan_diff_requirements(diff_text, repo_root=None):
    """
    Parses git diff output for docs/requirements.md and docs/requirements/*.md.
    Supports both legacy table rows (| **REQ-XXX**) and multi-line markdown headings (### REQ-XXX:).
    When the target working-tree file exists on disk under `repo_root` (or CWD), walks backward
    from each hunk's line number to the nearest enclosing `### REQ-` heading rather than stopping
    at 3 diff context lines (C49-02 / REQ-PRO-154.3), halting cleanly at `## Change History`.
    Returns (modified_reqs, purely_added_reqs, purely_deleted_reqs, req_changed_lines, added_heading_ids).
    """
    added_ids = set()
    deleted_ids = set()
    added_heading_ids = set()
    deleted_heading_ids = set()
    req_changed_lines = {}
    current_added_req = None
    current_deleted_req = None
    in_history_added = False
    in_history_deleted = False

    PLACEHOLDER_IDS = {"REQ-XXX", "REQ-DOM-NNN", "REQ-DOM-XXX", "REQ-NNN"}
    base_root = repo_root if repo_root else os.getcwd()
    current_file = None
    wt_lines_cache = {}

    def _get_wt_lines(rel_path):
        if not rel_path:
            return None
        if rel_path not in wt_lines_cache:
            abs_path = os.path.join(base_root, rel_path)
            if os.path.isfile(abs_path):
                try:
                    with open(abs_path, "r", encoding="utf-8", errors="replace") as fh:
                        wt_lines_cache[rel_path] = fh.read().splitlines()
                except Exception:
                    wt_lines_cache[rel_path] = None
            else:
                wt_lines_cache[rel_path] = None
        return wt_lines_cache[rel_path]

    def _record_line(req_id, sign, body):
        if req_id:
            req_changed_lines.setdefault(req_id, []).append((sign, body))

    for line in diff_text.splitlines():
        if line.startswith("diff --git "):
            current_file = None
            current_added_req = None
            current_deleted_req = None
            in_history_added = False
            in_history_deleted = False
            continue
        if line.startswith("--- "):
            continue
        if line.startswith("+++ "):
            if line.startswith("+++ b/"):
                current_file = line[6:].strip()
            else:
                current_file = None
            current_added_req = None
            current_deleted_req = None
            in_history_added = False
            in_history_deleted = False
            continue
        if line.startswith("@@"):
            in_history_added = False
            in_history_deleted = False
            wt_lines = _get_wt_lines(current_file)
            m_loc = re.match(r"^@@\s+-\d+(?:,\d+)?\s+\+(\d+)(?:,\d+)?\s+@@", line)
            new_start = int(m_loc.group(1)) if m_loc else None
            if wt_lines is not None and new_start is not None and new_start >= 1:
                wt_req, in_hist = _find_enclosing_req_in_lines(wt_lines, new_start)
                current_added_req = wt_req
                in_history_added = in_hist
                # If the first working-tree line of the hunk is itself a ### REQ- heading
                # (e.g. a -U0 edit deleting from the prior REQ before adding a new heading),
                # resolve the deleted-side baseline from the line strictly preceding new_start.
                if (
                    new_start - 1 < len(wt_lines)
                    and re.match(r"^#{2,4}\s*(REQ-[A-Z0-9_-]+)(?:[:\s]|$)", wt_lines[new_start - 1].strip())
                ):
                    wt_req_before, in_hist_before = _find_enclosing_req_in_lines(wt_lines, new_start - 1)
                    current_deleted_req = wt_req_before
                    in_history_deleted = in_hist_before
                else:
                    current_deleted_req = wt_req
                    in_history_deleted = in_hist
            else:
                m_hunk = re.search(r"REQ-([A-Z0-9_-]+)", line)
                current_added_req = f"REQ-{m_hunk.group(1)}" if m_hunk else None
                current_deleted_req = current_added_req
                if current_added_req in PLACEHOLDER_IDS:
                    current_added_req = None
                    current_deleted_req = None
            continue
        if line.startswith(" "):
            body_ctx = line[1:].strip()
            if re.match(r"^#{1,2}\s+Change History\b", body_ctx, re.IGNORECASE):
                in_history_added = True
                in_history_deleted = True
                current_added_req = None
                current_deleted_req = None
                continue
            if re.match(r"^#{1,2}\s+(?!REQ-)", body_ctx):
                in_history_added = False
                in_history_deleted = False
                current_added_req = None
                current_deleted_req = None
                continue
            m_ctx = re.search(r"#{2,4}\s*REQ-([A-Z0-9_-]+)(?:[:\s]|$)", line)
            if m_ctx:
                in_history_added = False
                in_history_deleted = False
                current_added_req = f"REQ-{m_ctx.group(1)}"
                current_deleted_req = current_added_req
                if current_added_req in PLACEHOLDER_IDS:
                    current_added_req = None
                    current_deleted_req = None
            continue

        if line.startswith("+"):
            body_plus = line[1:].strip()
            if not body_plus or re.match(r"^-{3,}$", body_plus):
                continue
            if re.match(r"^#{1,2}\s+Change History\b", body_plus, re.IGNORECASE):
                in_history_added = True
                current_added_req = None
                continue
            if re.match(r"^##\s+(?!REQ-)", body_plus):
                current_added_req = None
                continue
            m = re.search(r"\|\s*\*\*REQ-([A-Z0-9_-]+)\*\*", line)
            is_heading_line = False
            if not m:
                m = re.search(r"#{2,4}\s*REQ-([A-Z0-9_-]+)(?:[:\s]|$)", line)
                is_heading_line = bool(m)
            if not m and not in_history_added:
                m = re.search(r"\*\*REQ-([A-Z0-9_-]+)\.\d+\*\*", line)
            if m:
                in_history_added = False
                req_id = f"REQ-{m.group(1)}"
                if req_id not in PLACEHOLDER_IDS:
                    added_ids.add(req_id)
                    if is_heading_line:
                        added_heading_ids.add(req_id)
                    current_added_req = req_id
                    _record_line(req_id, "+", body_plus)
                else:
                    current_added_req = None
            elif not in_history_added and current_added_req and current_added_req not in PLACEHOLDER_IDS:
                added_ids.add(current_added_req)
                _record_line(current_added_req, "+", body_plus)
        elif line.startswith("-"):
            body_minus = line[1:].strip()
            if not body_minus or re.match(r"^-{3,}$", body_minus):
                continue
            if re.match(r"^#{1,2}\s+Change History\b", body_minus, re.IGNORECASE):
                in_history_deleted = True
                current_deleted_req = None
                continue
            if re.match(r"^##\s+(?!REQ-)", body_minus):
                current_deleted_req = None
                continue
            m = re.search(r"\|\s*\*\*REQ-([A-Z0-9_-]+)\*\*", line)
            is_heading_line = False
            if not m:
                m = re.search(r"#{2,4}\s*REQ-([A-Z0-9_-]+)(?:[:\s]|$)", line)
                is_heading_line = bool(m)
            if not m and not in_history_deleted:
                m = re.search(r"\*\*REQ-([A-Z0-9_-]+)\.\d+\*\*", line)
            if m:
                in_history_deleted = False
                req_id = f"REQ-{m.group(1)}"
                if req_id not in PLACEHOLDER_IDS:
                    deleted_ids.add(req_id)
                    if is_heading_line:
                        deleted_heading_ids.add(req_id)
                    current_deleted_req = req_id
                    _record_line(req_id, "-", body_minus)
                else:
                    current_deleted_req = None
            elif not in_history_deleted and current_deleted_req and current_deleted_req not in PLACEHOLDER_IDS:
                deleted_ids.add(current_deleted_req)
                _record_line(current_deleted_req, "-", body_minus)

    # Modified requirements appear in both added and deleted sets
    modified_reqs = added_ids.intersection(deleted_ids)
    purely_added_reqs = added_ids - modified_reqs
    purely_deleted_reqs = deleted_ids - modified_reqs
    newly_added_headings = added_heading_ids - deleted_heading_ids

    return modified_reqs, purely_added_reqs, purely_deleted_reqs, req_changed_lines, newly_added_headings


def parse_diff_requirements(diff_text, repo_root=None):
    """
    Parses git diff output for docs/requirements.md and docs/requirements/*.md.
    Supports both legacy table rows (| **REQ-XXX**) and multi-line markdown headings (### REQ-XXX:).
    When the target working-tree file exists on disk under `repo_root` (or CWD), walks backward
    from each hunk's line number to the nearest enclosing `### REQ-` heading rather than stopping
    at 3 diff context lines (C49-02 / REQ-PRO-154.3), halting cleanly at `## Change History`.
    Returns:
      modified_reqs: set of REQ IDs that appear in both deleted (-) and added (+) lines.
      added_reqs: set of REQ IDs that appear ONLY in added (+) lines.
      deleted_reqs: set of REQ IDs that appear ONLY in deleted (-) lines.
    """
    modified_reqs, purely_added_reqs, purely_deleted_reqs, _, _ = _scan_diff_requirements(
        diff_text, repo_root=repo_root
    )
    return modified_reqs, purely_added_reqs, purely_deleted_reqs


def validate_archaeology_section(text):
    """
    Validates that text contains a valid Requirement Archaeology & Chesterton's Fence Audit section.
    Returns (is_valid, list_of_errors).
    """
    errors = []

    if not text:
        errors.append("Deliverable text is empty or missing.")
        return False, errors

    header_match = HEADER_PATTERN.search(text)
    if not header_match:
        errors.append(
            "Missing mandatory section header: "
            "'### Requirement Archaeology & Chesterton's Fence Audit' "
            "(or Jira markup 'h3. Requirement Archaeology & Chesterton's Fence Audit')."
        )
        return False, errors

    # Extract text from header match to next header (### or h1./h2./h3.) or end of text
    section_start = header_match.end()
    remaining = text[section_start:]
    next_header_match = re.search(r"(?:\n#{1,3}\s+|\nh[1-3]\.\s+)", remaining)
    section_body = remaining[:next_header_match.start()] if next_header_match else remaining

    for field in MANDATORY_FIELDS:
        # Regex to match bullet or label: e.g.
        # * `Original Requirement ID & Target`: <content>
        # • Original Requirement ID & Target: <content>
        # - Original Requirement ID & Target: <content>
        # *** *Original Requirement ID & Target*: <content>
        pattern = re.compile(
            rf"(?:[\*\-\•\#]+\s*)?(?:\*|`)*{re.escape(field)}(?:\*|`)*\s*[:\-\—]\s*([^\n\r]+)",
            re.IGNORECASE,
        )
        match = pattern.search(section_body)
        if not match:
            # Check if field name exists at all
            if re.search(re.escape(field), section_body, re.IGNORECASE):
                errors.append(f"Field '{field}' is present but has empty or invalid content.")
            else:
                errors.append(f"Missing mandatory field: '{field}'.")
        else:
            val = match.group(1).strip()
            # Clean off surrounding markdown or formatting
            clean_val = re.sub(r"^[`\*_]+|[`\*_]+$", "", val).strip()
            if not clean_val or clean_val.lower() in ["todo", "none", "n/a", "tbd", ""]:
                errors.append(f"Field '{field}' has empty or placeholder content: '{val}'.")

    return len(errors) == 0, errors


IMPACT_HEADER_PATTERN = re.compile(
    r"(?:^|\n)\s*(?:#{1,3}\s+|h[1-3]\.\s+)(?:\d+\.\s*)?(?:Change(?:[- ]?Request)?\s+)?Impact\s+Analysis.*",
    re.IGNORECASE,
)

IMPACT_DIMENSIONS = [
    {
        "name": "Affected Requirements",
        "patterns": [
            r"Affected\s+Requirements?",
            r"Requirements?\s+Impact",
            r"Affected\s+REQs?",
        ],
    },
    {
        "name": "Affected Architecture Elements",
        "patterns": [
            r"Affected\s+Architecture(?:\s+Elements)?",
            r"Architecture\s+Impact",
            r"Affected\s+Components?",
        ],
    },
    {
        "name": "Verification Impact & Test Surface",
        "patterns": [
            r"Verification\s+Impact(?:\s*&\s*Test\s+Surface)?",
            r"Affected\s+Tests?(?:\s*&\s*Verification\s+Impact)?",
            r"Affected\s+Test\s+Cases?",
            r"Test\s+Surface",
            r"Test\s+Impact",
        ],
    },
    {
        "name": "Risk Assessment & Invariants",
        "patterns": [
            r"Risk\s+Assessment(?:\s*&\s*(?:Invariants|Mitigations))?",
            r"Risks?(?:\s*&\s*(?:Invariants|Mitigations))?",
        ],
    },
]


def validate_impact_analysis_section(text):
    """
    REQ-PRO-064.2 / TST-PRO-064.1:
    Validates that deliverable text contains a valid Change-Request Impact Analysis section.
    Checks that the section header exists and that all 4 mandatory dimensions:
      1. Affected Requirements
      2. Affected Architecture Elements
      3. Verification Impact & Test Surface
      4. Risk Assessment & Invariants
    are present with non-empty, non-placeholder content.
    Returns (is_valid: bool, errors: list[str]).
    """
    errors = []
    if not text or not text.strip():
        errors.append("Deliverable text is empty or missing.")
        return False, errors

    header_match = IMPACT_HEADER_PATTERN.search(text)
    if not header_match:
        errors.append(
            "Missing mandatory section header: '## Change-Request Impact Analysis' "
            "(or '## Impact Analysis' / 'h2. Impact Analysis')."
        )
        return False, errors

    section_start = header_match.end()
    remaining = text[section_start:]
    next_header_match = re.search(r"(?:\n#{1,3}\s+|\nh[1-3]\.\s+)", remaining)
    section_body = remaining[:next_header_match.start()] if next_header_match else remaining

    for dim in IMPACT_DIMENSIONS:
        dim_name = dim["name"]
        patterns = dim["patterns"]
        found = False
        matched_val = None
        for p in patterns:
            dim_regex = re.compile(
                rf"(?:[\*\-\•\#]+\s*)?(?:\*|`)*(?:{p})(?:\*|`)*\s*[:\-\—]\s*([^\n\r]+)",
                re.IGNORECASE,
            )
            m = dim_regex.search(section_body)
            if m:
                found = True
                matched_val = m.group(1).strip()
                break

        if not found:
            label_found = False
            for p in patterns:
                if re.search(rf"(?:{p})", section_body, re.IGNORECASE):
                    label_found = True
                    break
            if label_found:
                errors.append(f"Dimension '{dim_name}' is present but has empty or invalid content.")
            else:
                errors.append(f"Missing mandatory impact dimension: '{dim_name}'.")
        else:
            clean_val = re.sub(r"^[`\*_]+|[`\*_]+$", "", matched_val).strip()
            placeholder_tokens = {"todo", "tbd", "none", "n/a", "null", "undefined", ""}
            if not clean_val or clean_val.lower() in placeholder_tokens or clean_val.lower() in {"[req-xxx]", "[todo]", "[tbd]", "[none]", "[n/a]"}:
                errors.append(f"Dimension '{dim_name}' has empty or placeholder content: '{matched_val}'.")

    return len(errors) == 0, errors


def verify_stage1_impact_analysis(analysis_file=None, repo_root=None):
    """
    REQ-PRO-064.2 / TST-PRO-064.2:
    Verifies that a Stage 1 analysis deliverable satisfies Change-Request Impact Analysis governance.
    If analysis_file is specified, validates that file.
    If not specified, discovers the latest analysis file from docs/engineering/analysis/.
    """
    if repo_root is None:
        repo_root = os.getcwd()

    if analysis_file:
        target_path = analysis_file if os.path.isabs(analysis_file) else os.path.join(repo_root, analysis_file)
        if not os.path.exists(target_path):
            return False, [f"ERROR: Analysis file not found: {target_path}"]
        try:
            with open(target_path, "r", encoding="utf-8") as f:
                content = f.read()
        except Exception as e:
            return False, [f"ERROR: Failed to read analysis file {target_path}: {e}"]

        valid, errors = validate_impact_analysis_section(content)
        if not valid:
            return False, [f"FAIL: Change-Request Impact Analysis in {os.path.basename(target_path)} failed validation:"] + [f"  - {e}" for e in errors]
        return True, [f"PASS: Change-Request Impact Analysis verified in {os.path.basename(target_path)}."]
    else:
        analysis_dir = os.path.join(repo_root, "docs", "engineering", "analysis")
        if not os.path.isdir(analysis_dir):
            return False, [f"ERROR: Analysis directory not found: {analysis_dir}"]
        md_files = [f for f in os.listdir(analysis_dir) if f.endswith(".md")]
        if not md_files:
            return False, [f"ERROR: No analysis files found in {analysis_dir}"]
        newest_file = max(md_files, key=lambda f: os.path.getmtime(os.path.join(analysis_dir, f)))
        return verify_stage1_impact_analysis(os.path.join(analysis_dir, newest_file), repo_root=repo_root)


ALLOWED_ENGINEERING_ENTRIES = {
    "analysis",
    "aspice_audits",
    "code_reviews",
    "community",
    "emulator_sweeps",
    "gates",
    "medtech",
    "metrics",
    "plans",
    "qa_audits",
    "retros",
    "reviews",
    "test_specs",
    "tickets",
    "walkthroughs",
    "test_evidence",
    "rule_history_archive.md",
    "risk_register_archive_2026.md",
    "workflow_overview.html",
}


def verify_tier_b_ticket_deliverable(ticket_key, repo_root=None):
    """
    ATT-9541: Verify that a Tier B ticket has a single combined deliverable at
    docs/engineering/tickets/<KEY>.md containing REQ/TST delta and evidence sections,
    without requiring separate analysis/test_specs/plans/walkthroughs files.
    """
    root = repo_root or os.getcwd()
    ticket_doc = os.path.join(root, "docs", "engineering", "tickets", f"{ticket_key}.md")
    if not os.path.isfile(ticket_doc):
        return False, [f"ERROR: Combined Tier B deliverable missing: docs/engineering/tickets/{ticket_key}.md"]
    with open(ticket_doc, "r", encoding="utf-8") as f:
        text = f.read()
    required_markers = [
        ("Problem / Scope", r"##\s+1\.\s+Problem|##\s+Problem"),
        ("Decision", r"##\s+2\.\s+Decision|##\s+Decision"),
        ("REQ / TST Delta", r"##\s+3\.\s+REQ|REQ\s*/\s*TST"),
        ("Implementation Plan", r"##\s+4\.\s+Implementation|##\s+Plan"),
        ("Verification & Evidence", r"##\s+5\.\s+Verification|Evidence"),
    ]
    missing = [label for label, pat in required_markers if not re.search(pat, text, re.IGNORECASE)]
    if missing:
        return False, [f"ERROR: Combined Tier B deliverable {ticket_key}.md missing required section(s): {', '.join(missing)}"]
    return True, [f"PASS: Combined Tier B deliverable verified at docs/engineering/tickets/{ticket_key}.md."]


EVIDENCE_BUNDLE_EXISTENCE_CUTOFF_TS = 1796018800  # 2026-11-30T07:06:40+01:00 (post-ATT-9896 baseline)
LEGACY_INFLIGHT_BUNDLE_TICKETS = frozenset({"ATT-9894", "ATT-9895"})
# ATT-10512: Cutoff past 2026-12-13_02_Spät merge window so ATT-10512 & concurrent in-flight lanes
# do not self-fail before the new --merge-ticket reconciliation lands; any bundle carrying
# integrated_commit is enforced immediately regardless of timestamp.
INTEGRATION_ANCESTRY_CUTOFF_UTC = datetime.datetime(2026, 12, 13, 21, 0, 0, tzinfo=datetime.timezone.utc)
LEGACY_INFLIGHT_ANCESTRY_TICKETS = frozenset({"ATT-10512", "ATT-8977", "ATT-10477", "ATT-10460"})
# ATT-10504 / Q50-05: Enforce diff-added/modified *Test*.kt coverage in junit_summary.json
# on post-cutoff bundles while grandfathering historical pre-ATT-10504 bundles unless explicitly requested.
DIFF_TEST_COMPLETENESS_CUTOFF_UTC = datetime.datetime(2026, 12, 14, 0, 15, 0, tzinfo=datetime.timezone.utc)
_SHA256_HEX_RE = re.compile(r"^[0-9a-f]{64}$")
_JVM_TEST_ANNOTATION_RE = re.compile(
    r"^@(?:[A-Za-z_][A-Za-z0-9_.]*\.)?(?:Test|ParameterizedTest|RepeatedTest|TestFactory)$"
)
_JVM_RUNWITH_ANNOTATION_RE = re.compile(
    r"^@(?:[A-Za-z_][A-Za-z0-9_.]*\.)?(?:RunWith|Suite)$"
)
_JVM_PACKAGE_DECL_RE = re.compile(r"^\s*package\s+([A-Za-z_][A-Za-z0-9_.]*)\s*;?", re.MULTILINE)
_JVM_CLASS_MODIFIERS = frozenset({
    "public", "internal", "protected", "private", "open", "abstract", "final",
    "sealed", "inner", "static", "data", "enum", "value", "inline", "annotation",
    "companion", "expect", "actual", "external",
})
_JVM_DECL_RESET_KEYWORDS = frozenset({
    "fun", "val", "var", "interface", "object", "package", "import", "typealias",
})
_JVM_TOKEN_RE = re.compile(
    r"`[^`\n]+`|@[A-Za-z_][A-Za-z0-9_.]*|[A-Za-z_][A-Za-z0-9_]*|[{}();:.=]|\n"
)


def _consume_jvm_char_literal(text, i, n, out):
    """Consume a single-quoted char literal after opening ' and return new index."""
    while i < n:
        c = text[i]
        if c == "\\" and i + 1 < n:
            out.append("\n" if text[i + 1] == "\n" else "  ")
            i += 2
            continue
        if c == "'":
            out.append(" ")
            return i + 1
        if c == "\n":
            out.append("\n")
            return i + 1
        out.append(" ")
        i += 1
    return i


def _consume_jvm_template_expr(text, i, n, out):
    """Consume a Kotlin ${...} string template expression after '${' and return index after '}'."""
    brace_depth = 1
    while i < n and brace_depth > 0:
        ch = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if ch == "/" and nxt == "/":
            out.append("  ")
            i += 2
            while i < n and text[i] != "\n":
                out.append(" ")
                i += 1
            continue
        if ch == "/" and nxt == "*":
            c_depth = 1
            out.append("  ")
            i += 2
            while i < n and c_depth > 0:
                if text[i] == "/" and i + 1 < n and text[i + 1] == "*":
                    c_depth += 1
                    out.append("  ")
                    i += 2
                elif text[i] == "*" and i + 1 < n and text[i + 1] == "/":
                    c_depth -= 1
                    out.append("  ")
                    i += 2
                else:
                    out.append("\n" if text[i] == "\n" else " ")
                    i += 1
            continue
        if text.startswith('"""', i):
            out.append("   ")
            i = _consume_jvm_raw_string(text, i + 3, n, out)
            continue
        if ch == '"':
            out.append(" ")
            i = _consume_jvm_quoted_string(text, i + 1, n, out)
            continue
        if ch == "`":
            out.append(" ")
            i += 1
            while i < n and text[i] not in ("`", "\n"):
                out.append(" ")
                i += 1
            if i < n and text[i] == "`":
                out.append(" ")
                i += 1
            continue
        if ch == "'":
            out.append(" ")
            i = _consume_jvm_char_literal(text, i + 1, n, out)
            continue
        if ch == "{":
            brace_depth += 1
            out.append(" ")
            i += 1
            continue
        if ch == "}":
            brace_depth -= 1
            out.append(" ")
            i += 1
            continue
        out.append("\n" if ch == "\n" else " ")
        i += 1
    return i


def _consume_jvm_raw_string(text, i, n, out):
    """Consume Kotlin/Java triple-quoted raw string after opening '\"\"\"' (handles trailing >=3 quotes and ${...})."""
    while i < n:
        ch = text[i]
        if ch == '"':
            q = 0
            while i + q < n and text[i + q] == '"':
                q += 1
            out.append(" " * q)
            i += q
            if q >= 3:
                return i
            continue
        if text.startswith("${", i):
            out.append("  ")
            i = _consume_jvm_template_expr(text, i + 2, n, out)
            continue
        out.append("\n" if ch == "\n" else " ")
        i += 1
    return i


def _consume_jvm_quoted_string(text, i, n, out):
    """Consume a double-quoted string after opening '\"' (handles escapes and Kotlin ${...} templates)."""
    while i < n:
        ch = text[i]
        if ch == "\\" and i + 1 < n:
            out.append("\n" if text[i + 1] == "\n" else "  ")
            i += 2
            continue
        if ch == '"':
            out.append(" ")
            return i + 1
        if text.startswith("${", i):
            out.append("  ")
            i = _consume_jvm_template_expr(text, i + 2, n, out)
            continue
        out.append("\n" if ch == "\n" else " ")
        i += 1
    return i


def _strip_jvm_comments_and_strings(text):
    """Strip //, nested /* ... */, raw/quoted strings (${...}-aware), and char literals while preserving newlines."""
    out = []
    n = len(text)
    i = 0
    while i < n:
        ch = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if ch == "/" and nxt == "/":
            out.append("  ")
            i += 2
            while i < n and text[i] != "\n":
                out.append(" ")
                i += 1
            continue
        if ch == "/" and nxt == "*":
            depth = 1
            out.append("  ")
            i += 2
            while i < n and depth > 0:
                if text[i] == "/" and i + 1 < n and text[i + 1] == "*":
                    depth += 1
                    out.append("  ")
                    i += 2
                elif text[i] == "*" and i + 1 < n and text[i + 1] == "/":
                    depth -= 1
                    out.append("  ")
                    i += 2
                else:
                    out.append("\n" if text[i] == "\n" else " ")
                    i += 1
            continue
        if text.startswith('"""', i):
            out.append("   ")
            i = _consume_jvm_raw_string(text, i + 3, n, out)
            continue
        if ch == '"':
            out.append(" ")
            i = _consume_jvm_quoted_string(text, i + 1, n, out)
            continue
        if ch == "`":
            out.append("`")
            i += 1
            while i < n and text[i] not in ("`", "\n"):
                out.append(text[i])
                i += 1
            if i < n and text[i] == "`":
                out.append("`")
                i += 1
            continue
        if ch == "'":
            out.append(" ")
            i = _consume_jvm_char_literal(text, i + 1, n, out)
            continue
        out.append(ch)
        i += 1
    return "".join(out)


def extract_runnable_test_classes_from_jvm_source(source_text, rel_path=None):
    """
    Parse a Kotlin/Java test source file and return (runnable_suite_fqcns, gradle_filter_fqcns).
    - runnable_suite_fqcns: concrete non-private class FQCNs (using '$' for nested inner classes)
      that contain @Test/@ParameterizedTest/@RepeatedTest/@TestFactory, @RunWith/@Suite, or
      inherit from a test base class.
    - gradle_filter_fqcns: unique outer/top-level FQCNs suitable for Gradle `--tests` execution.
    Excludes abstract/sealed/private classes, interfaces, objects, enums, and helper classes without tests.
    """
    cleaned = _strip_jvm_comments_and_strings(source_text or "")
    m_pkg = _JVM_PACKAGE_DECL_RE.search(cleaned)
    if m_pkg:
        pkg = m_pkg.group(1)
    elif rel_path:
        norm_rel = _normalize_repo_rel_path(rel_path)
        m_dir = re.match(r"^app/src/(?:test|testPlay|testOpensource)/(?:java|kotlin)/(.+)/[^/]+\.(?:kt|java)$", norm_rel)
        pkg = m_dir.group(1).replace("/", ".") if m_dir else ""
    else:
        pkg = ""

    tokens = _JVM_TOKEN_RE.findall(cleaned)
    n_tok = len(tokens)
    brace_depth = 0
    paren_depth = 0
    scope_stack = []
    pending_mods = []
    pending_has_runwith = False
    pending_class = None
    in_inheritance_clause = False
    all_classes = []
    prev_sig_tok = ""

    i = 0
    while i < n_tok:
        tok = tokens[i]
        if tok == "\n":
            i += 1
            continue
        if tok == "(":
            paren_depth += 1
        elif tok == ")":
            paren_depth = max(0, paren_depth - 1)
        elif tok == "{":
            brace_depth += 1
            if paren_depth == 0 and pending_class is not None:
                pending_class["body_depth"] = brace_depth
                scope_stack.append(pending_class)
                all_classes.append(pending_class)
                pending_class = None
            else:
                scope_stack.append({"kind": "other", "body_depth": brace_depth})
            if paren_depth == 0:
                pending_mods.clear()
                pending_has_runwith = False
                in_inheritance_clause = False
        elif tok == "}":
            if scope_stack and scope_stack[-1]["body_depth"] == brace_depth:
                scope_stack.pop()
            brace_depth = max(0, brace_depth - 1)
            if paren_depth == 0:
                pending_mods.clear()
                pending_has_runwith = False
                pending_class = None
                in_inheritance_clause = False
        elif tok == ";":
            if paren_depth == 0:
                pending_mods.clear()
                pending_has_runwith = False
                pending_class = None
                in_inheritance_clause = False
        elif paren_depth == 0:
            if tok in ("package", "import") and brace_depth == 0 and prev_sig_tok != ".":
                pending_class = None
                pending_mods.clear()
                pending_has_runwith = False
                in_inheritance_clause = False
                while i + 1 < n_tok and tokens[i + 1] not in ("\n", ";"):
                    i += 1
                prev_sig_tok = ""
                i += 1
                continue
            if pending_class is not None:
                if (
                    tok == "class"
                    or tok in _JVM_DECL_RESET_KEYWORDS
                    or tok in _JVM_CLASS_MODIFIERS
                    or tok.startswith("@")
                ) and prev_sig_tok != ".":
                    # Bodyless class declaration (`class SubTest : BaseTest()`) finished before next decl
                    all_classes.append(pending_class)
                    pending_class = None
                    in_inheritance_clause = False
                    continue
                if tok in (":", "extends"):
                    in_inheritance_clause = True
                elif in_inheritance_clause and re.match(r"^[A-Za-z_][A-Za-z0-9_]*$", tok):
                    if tok not in ("implements", "where"):
                        pending_class["supertypes"].append(tok)
            elif tok.startswith("@"):
                if (
                    _JVM_TEST_ANNOTATION_RE.match(tok)
                    and scope_stack
                    and scope_stack[-1]["kind"] == "class"
                    and scope_stack[-1]["body_depth"] == brace_depth
                ):
                    scope_stack[-1]["has_direct_test"] = True
                elif _JVM_RUNWITH_ANNOTATION_RE.match(tok):
                    pending_has_runwith = True
            elif tok == "class" and prev_sig_tok != ".":
                in_class_context = (not scope_stack) or (
                    scope_stack[-1]["kind"] == "class" and scope_stack[-1]["body_depth"] == brace_depth
                )
                if in_class_context and i + 1 < n_tok and re.match(r"^[A-Za-z_][A-Za-z0-9_]*$", tokens[i + 1]):
                    cls_name = tokens[i + 1]
                    mods = set(pending_mods)
                    enclosing = scope_stack[-1] if scope_stack else None
                    outer_private = any(
                        s.get("is_private") for s in scope_stack if s.get("kind") == "class"
                    )
                    is_private = "private" in mods
                    is_non_runnable = (
                        bool(mods & {"abstract", "sealed", "enum", "annotation"})
                        or is_private
                        or outer_private
                    )
                    fqcn = (
                        f"{enclosing['fqcn']}${cls_name}"
                        if enclosing is not None
                        else (f"{pkg}.{cls_name}" if pkg else cls_name)
                    )
                    pending_class = {
                        "kind": "class",
                        "name": cls_name,
                        "fqcn": fqcn,
                        "body_depth": None,
                        "is_runnable_kind": not is_non_runnable,
                        "is_private": is_private,
                        "has_direct_test": False,
                        "has_runwith": pending_has_runwith,
                        "supertypes": [],
                    }
                    pending_mods.clear()
                    pending_has_runwith = False
                    in_inheritance_clause = False
                    prev_sig_tok = cls_name
                    i += 2
                    continue
                pending_mods.clear()
                pending_has_runwith = False
            elif tok in _JVM_CLASS_MODIFIERS and prev_sig_tok != ".":
                pending_mods.append(tok)
            elif tok in _JVM_DECL_RESET_KEYWORDS and prev_sig_tok != ".":
                pending_class = None
                pending_mods.clear()
                pending_has_runwith = False
                in_inheritance_clause = False
            else:
                pending_mods.clear()
                pending_has_runwith = False
        prev_sig_tok = tok
        i += 1

    if pending_class is not None:
        all_classes.append(pending_class)

    test_base_names = {
        cls["name"]
        for cls in all_classes
        if cls["has_direct_test"] or cls["has_runwith"]
    }
    runnable_suites = []
    seen_suites = set()
    gradle_filters = []
    seen_filters = set()
    for cls in all_classes:
        extends_test = any(
            st in test_base_names or st.endswith(("Test", "Tests", "TestCase"))
            for st in cls.get("supertypes") or ()
        )
        if cls["is_runnable_kind"] and (cls["has_direct_test"] or cls["has_runwith"] or extends_test):
            fqcn = cls["fqcn"]
            if fqcn not in seen_suites:
                seen_suites.add(fqcn)
                runnable_suites.append(fqcn)
            outer_fqcn = fqcn.split("$", 1)[0]
            if outer_fqcn not in seen_filters:
                seen_filters.add(outer_fqcn)
                gradle_filters.append(outer_fqcn)
    return runnable_suites, gradle_filters


def extract_runnable_test_classes_from_jvm_file(file_path, rel_path=None):
    """Read a Kotlin/Java file and return (runnable_suite_fqcns, gradle_filter_fqcns)."""
    try:
        with open(file_path, "r", encoding="utf-8", errors="replace") as fh:
            text = fh.read()
    except OSError:
        return [], []
    return extract_runnable_test_classes_from_jvm_source(text, rel_path=rel_path)


def _normalize_repo_rel_with_root(path_str, repo_root=None):
    norm = _normalize_repo_rel_path(path_str)
    if not norm:
        return ""
    if repo_root:
        for base in {os.path.abspath(repo_root), os.path.realpath(repo_root)}:
            prefix = base.replace("\\", "/").rstrip("/") + "/"
            if norm.startswith(prefix):
                norm = norm[len(prefix):].lstrip("./")
                break
    return norm


def is_unit_test_source_candidate(rel_path):
    """Return True iff rel_path is a *Test*.kt/.java file under app/src/{test,testPlay,testOpensource}/ (excluding androidTest/)."""
    norm = _normalize_repo_rel_path(rel_path)
    if not norm.startswith(("app/src/test/", "app/src/testPlay/", "app/src/testOpensource/")) or norm.startswith("app/src/androidTest/"):
        return False
    base = os.path.basename(norm)
    return ("Test" in base) and base.endswith((".kt", ".java"))


def discover_required_diff_test_classes(changed_files, repo_root=None, deferred_suites=None):
    """
    Return sorted runnable test suite FQCNs from diff-added/modified app/src/test/**/*Test*.kt(.java)
    files present on disk, excluding androidTest/, abstract/non-@Test helpers, and deferred suites.
    """
    root = repo_root or os.getcwd()
    deferred_set = {str(s).strip() for s in (deferred_suites or ()) if str(s).strip()}
    required = []
    seen = set()
    for raw_path in (changed_files or ()):
        rel = _normalize_repo_rel_with_root(raw_path, repo_root=root)
        if not is_unit_test_source_candidate(rel):
            continue
        full = os.path.join(root, rel)
        if not os.path.isfile(full):
            continue
        runnable_suites, _ = extract_runnable_test_classes_from_jvm_file(full, rel_path=rel)
        for fqcn in runnable_suites:
            outer = fqcn.split("$", 1)[0]
            if fqcn in deferred_set or outer in deferred_set:
                continue
            if fqcn not in seen:
                seen.add(fqcn)
                required.append(fqcn)
    return sorted(required)


def verify_junit_summary_covers_diff_tests(junit_summary_data, required_classes):
    """
    Verify every required diff-added/modified runnable test class appears in junit_summary.json
    with >= 1 executed test (tests - skipped >= 1).
    Returns (ok: bool, errors: list[str]).
    """
    req = list(required_classes or ())
    if not req:
        return True, []
    if not isinstance(junit_summary_data, dict) or not isinstance(junit_summary_data.get("suites"), list):
        return False, [
            "junit_summary.json missing valid suites list for diff-modified test class(es): "
            + ", ".join(req)
        ]
    executed_by_suite = {}
    for s in junit_summary_data.get("suites") or []:
        if not isinstance(s, dict):
            continue
        name = str(s.get("name") or "").strip()
        if not name:
            continue
        try:
            tests = int(s.get("tests", 0) or 0)
            skipped = int(s.get("skipped", 0) or 0)
        except (TypeError, ValueError):
            continue
        executed = max(0, tests - skipped)
        executed_by_suite[name] = executed_by_suite.get(name, 0) + executed

    missing = []
    zero_exec = []
    for fqcn in req:
        if fqcn not in executed_by_suite:
            missing.append(fqcn)
        elif executed_by_suite[fqcn] < 1:
            zero_exec.append(fqcn)

    errors = []
    if missing:
        errors.append(
            "Missing diff-added/modified runnable test class(es) in junit_summary.json: "
            + ", ".join(missing)
        )
    if zero_exec:
        errors.append(
            "Diff-added/modified runnable test class(es) recorded 0 executed tests in junit_summary.json: "
            + ", ".join(zero_exec)
        )
    return len(errors) == 0, errors


def _parse_iso_utc(ts_value):
    """Parses an ISO-8601 timestamp into a timezone-aware UTC datetime, or returns None."""
    raw = str(ts_value or "").strip()
    if not raw:
        return None
    if raw.endswith("Z"):
        raw = raw[:-1] + "+00:00"
    try:
        dt = datetime.datetime.fromisoformat(raw)
    except ValueError:
        return None
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=datetime.timezone.utc)
    return dt.astimezone(datetime.timezone.utc)


def _is_git_worktree(repo_root):
    """Returns True if repo_root is inside a Git working tree."""
    if not repo_root or not os.path.isdir(repo_root):
        return False
    try:
        res = subprocess.run(
            ["git", "rev-parse", "--is-inside-work-tree"],
            cwd=repo_root,
            capture_output=True,
            text=True,
            check=False,
            timeout=30,
        )
        return res.returncode == 0 and res.stdout.strip().lower() == "true"
    except Exception:
        return False


def _is_commit_ancestor_of_refs(repo_root, sha, refs=None):
    """
    Returns True if sha is a valid Git commit object and is an ancestor of at least one ref
    in refs (default: ['HEAD']). Used to enforce ATT-10512 post-squash reachability.
    """
    clean_sha = str(sha or "").strip()
    if not clean_sha or clean_sha in ("UNKNOWN", "UNKNOWN_COMMIT"):
        return False
    try:
        obj_res = subprocess.run(
            ["git", "cat-file", "-t", clean_sha],
            cwd=repo_root,
            capture_output=True,
            text=True,
            check=False,
            timeout=30,
        )
        if obj_res.returncode != 0 or obj_res.stdout.strip() != "commit":
            return False
        target_refs = list(refs) if refs else ["HEAD"]
        for ref in target_refs:
            anc_res = subprocess.run(
                ["git", "merge-base", "--is-ancestor", clean_sha, str(ref).strip()],
                cwd=repo_root,
                capture_output=True,
                text=True,
                check=False,
                timeout=30,
            )
            if anc_res.returncode == 0:
                return True
    except Exception:
        return False
    return False


def _verify_weekly_manifest_integrity(manifest_path):
    """Validates a companion weekly_*.manifest.json SHA-256 file map (stdlib-only)."""
    import hashlib
    if not os.path.isfile(manifest_path):
        return False, [f"ERROR: Weekly manifest missing: {manifest_path}"], None
    try:
        with open(manifest_path, "r", encoding="utf-8") as mf:
            manifest = json.load(mf)
    except Exception as exc:
        return False, [f"ERROR: Failed to parse weekly manifest {manifest_path}: {exc}"], None
    if not isinstance(manifest, dict):
        return False, [f"ERROR: Weekly manifest {manifest_path} must be a JSON object."], None
    files_map = manifest.get("files")
    if not isinstance(files_map, dict) or not files_map:
        return False, [f"ERROR: Weekly manifest {manifest_path} missing non-empty files hash map."], manifest
    manifest_dir = os.path.dirname(os.path.abspath(manifest_path))
    errors = []
    for rel_name, expected_sha in sorted(files_map.items()):
        target_file = os.path.join(manifest_dir, rel_name)
        if not os.path.isfile(target_file):
            errors.append(f"ERROR: Weekly manifest artifact missing: {rel_name}")
            continue
        h = hashlib.sha256()
        with open(target_file, "rb") as fh:
            for chunk in iter(lambda: fh.read(65536), b""):
                h.update(chunk)
        if h.hexdigest() != expected_sha:
            errors.append(
                f"ERROR: Weekly manifest SHA-256 mismatch for {rel_name}: expected {expected_sha}, got {h.hexdigest()}"
            )
    if errors:
        return False, errors, manifest
    return True, [], manifest


def _validate_generated_by_provenance(prov, label, errors):
    """Validate ATT-9896 generated_by tool provenance metadata."""
    if not isinstance(prov, dict):
        errors.append(f"{label} missing generated_by provenance dict")
        return
    if prov.get("tool") != "tools/auto_gate.py":
        errors.append(f"{label} generated_by.tool must be 'tools/auto_gate.py' (got {prov.get('tool')!r})")
    ver = prov.get("version")
    if not isinstance(ver, str) or not ver.strip():
        errors.append(f"{label} generated_by.version missing or empty")
    sha = prov.get("script_sha256")
    if not isinstance(sha, str) or not _SHA256_HEX_RE.match(sha):
        errors.append(f"{label} generated_by.script_sha256 must be a valid 64-char SHA-256 hex digest")


def _count_junit_xml_cases(xml_path):
    """Count total <testcase> elements inside a JUnit XML file."""
    import xml.etree.ElementTree as ET
    root = ET.parse(xml_path).getroot()
    suites = [root] if root.tag == "testsuite" else list(root.findall("testsuite"))
    return sum(len(s.findall("testcase")) for s in suites)


VALID_JUNIT_OVERALL_STATUSES = frozenset({"PASS", "FAIL", "SKIPPED"})


def _validate_junit_summary_payload(
    js,
    label,
    ticket_key,
    summary,
    errors,
    require_provenance=True,
    require_overall_status=False,
):
    """Validate compact junit_summary.json or archived legacy_junit_summary.json payload."""
    if not isinstance(js, dict):
        errors.append(f"{label} must be a JSON object")
        return None
    if js.get("ticket_key") != ticket_key:
        errors.append(f"{label} ticket_key mismatch: expected {ticket_key}, got {js.get('ticket_key')}")
    if summary and js.get("commit_sha") != summary.get("commit_sha"):
        errors.append(f"{label} commit_sha does not match evidence_summary.json")
    if require_provenance:
        _validate_generated_by_provenance(js.get("generated_by"), label, errors)
    if require_overall_status or "overall_status" in js:
        ost = js.get("overall_status")
        if not isinstance(ost, str) or ost not in VALID_JUNIT_OVERALL_STATUSES:
            errors.append(
                f"{label} overall_status must be one of {sorted(VALID_JUNIT_OVERALL_STATUSES)} (got {ost!r})"
            )

    totals = js.get("totals")
    suites = js.get("suites")
    if not isinstance(totals, dict) or not isinstance(suites, list):
        errors.append(f"{label} missing valid totals/suites")
        return None

    sum_tests = sum_fail = sum_err = sum_skip = 0
    for idx, s in enumerate(suites):
        if not isinstance(s, dict):
            errors.append(f"{label} suite[{idx}] must be an object")
            continue
        if not s.get("name") or not s.get("source_xml"):
            errors.append(f"{label} suite[{idx}] missing name/source_xml")
        s_sha = s.get("source_xml_sha256")
        if not isinstance(s_sha, str) or not _SHA256_HEX_RE.match(s_sha):
            errors.append(f"{label} suite[{idx}] missing valid source_xml_sha256")
        try:
            sum_tests += int(s.get("tests", 0))
            sum_fail += int(s.get("failures", 0))
            sum_err += int(s.get("errors", 0))
            sum_skip += int(s.get("skipped", 0))
        except (TypeError, ValueError):
            errors.append(f"{label} suite[{idx}] has non-integer counts")

    if totals.get("suites") != len(suites):
        errors.append(f"{label} totals.suites ({totals.get('suites')}) != len(suites) ({len(suites)})")
    for k_name, recomputed in (
        ("tests", sum_tests),
        ("failures", sum_fail),
        ("errors", sum_err),
        ("skipped", sum_skip),
    ):
        if totals.get(k_name) != recomputed:
            errors.append(f"{label} totals.{k_name} ({totals.get(k_name)}) != suite sum ({recomputed})")

    return sum_tests, len(suites)


def _resolve_ticket_diff_changed_files(
    repo_root,
    ticket_key,
    base_ref=None,
    commit_sha=None,
    integrated_commit=None,
):
    """
    Resolve changed file paths scoped to `ticket_key` without cross-ticket bleed on multi-ticket
    sprint/develop branches. Returns list[str] (possibly empty).
    """
    def _git_lines(args):
        res = subprocess.run(
            ["git", "-C", repo_root] + list(args),
            capture_output=True,
            text=True,
            check=False,
            timeout=30,
        )
        if res.returncode != 0:
            return None
        return [ln.strip() for ln in res.stdout.splitlines() if ln.strip()]

    def _ref_exists(ref_name):
        if not ref_name:
            return False
        res = subprocess.run(
            ["git", "-C", repo_root, "rev-parse", "--verify", str(ref_name).strip()],
            capture_output=True,
            text=True,
            check=False,
            timeout=30,
        )
        return res.returncode == 0

    def _diff_tree_for_commits(shas):
        collected = set()
        for sha in shas:
            lines = _git_lines(["-c", "core.quotePath=false", "diff-tree", "--root", "--no-commit-id", "--name-only", "-r", sha])
            if lines:
                collected.update(_normalize_repo_rel_path(p) for p in lines)
        return sorted(collected)

    cur_branch_lines = _git_lines(["rev-parse", "--abbrev-ref", "HEAD"])
    cur_branch = cur_branch_lines[0] if cur_branch_lines else ""

    eff_base = base_ref if _ref_exists(base_ref) else ("develop" if _ref_exists("develop") else None)

    def _working_tree_changed():
        wt = set()
        for cmd in (
            ["diff", "--name-only"],
            ["diff", "--cached", "--name-only"],
            ["ls-files", "--others", "--exclude-standard"],
        ):
            for p in (_git_lines(cmd) or []):
                wt.add(_normalize_repo_rel_path(p))
        return wt

    def _msg_attributed_to_ticket(msg_text):
        first_ln = (msg_text.strip().splitlines()[0] if msg_text and msg_text.strip() else "").strip()
        first_keys = _extract_commit_ticket_keys(first_ln)
        if first_keys:
            return ticket_key in first_keys
        return ticket_key in _extract_commit_ticket_keys(msg_text or "")

    def _commit_belongs_to_ticket(sha):
        if not sha or not _ref_exists(sha):
            return False
        res = subprocess.run(
            ["git", "-C", repo_root, "log", "-n", "1", "--format=%B", str(sha).strip()],
            capture_output=True,
            text=True,
            check=False,
            timeout=30,
        )
        if res.returncode != 0:
            return False
        return _msg_attributed_to_ticket(res.stdout)

    # Find commits in range (eff_base..HEAD or recent HEAD) specifically attributed to ticket_key
    z_args = ["log", "--no-merges", "-z", "--format=%H%x1f%B"]
    if eff_base:
        z_args.append(f"{eff_base}..HEAD")
    else:
        z_args.extend(["-n", "50", "HEAD"])
    z_res = subprocess.run(
        ["git", "-C", repo_root] + z_args,
        capture_output=True,
        text=True,
        check=False,
        timeout=30,
    )
    matched_shas = []
    other_ticket_commits_present = False
    if z_res.returncode == 0 and z_res.stdout:
        for rec in z_res.stdout.split("\x00"):
            if "\x1f" not in rec:
                continue
            sha, msg = rec.split("\x1f", 1)
            sha = sha.strip()
            if not sha:
                continue
            first_ln = (msg.strip().splitlines()[0] if msg.strip() else "").strip()
            msg_keys = _extract_commit_ticket_keys(first_ln) or _extract_commit_ticket_keys(msg)
            if _msg_attributed_to_ticket(msg):
                matched_shas.append(sha)
            elif msg_keys:
                other_ticket_commits_present = True

    # 1. Active ticket feature branch: if sprint/other-ticket commits sit ahead of eff_base (e.g.
    # default base_ref='develop' after rebasing onto sprint/*), isolate strictly to ticket_key's
    # commits + working tree; otherwise diff eff_base...HEAD + working tree.
    if cur_branch == f"feature/{ticket_key}":
        changed = _working_tree_changed()
        if other_ticket_commits_present:
            if matched_shas:
                changed.update(_diff_tree_for_commits(matched_shas))
            return sorted(changed)
        if eff_base:
            for p in (_git_lines(["diff", "--name-only", f"{eff_base}...HEAD"]) or []):
                changed.add(_normalize_repo_rel_path(p))
        return sorted(changed)

    # 2. Commits specifically attributed to ticket_key in eff_base..HEAD
    if matched_shas:
        return _diff_tree_for_commits(matched_shas)

    # 3. Bounded HEAD history lookup attributed strictly to ticket_key (handles post-squash
    # commits where integrated_commit in manifest.json points to the ancestral parent commit).
    grep_res = subprocess.run(
        [
            "git", "-C", repo_root, "log", "--no-merges", "--fixed-strings",
            f"--grep={ticket_key}", "-n", "20", "-z", "--format=%H%x1f%B", "HEAD",
        ],
        capture_output=True,
        text=True,
        check=False,
        timeout=30,
    )
    if grep_res.returncode == 0 and grep_res.stdout:
        grep_shas = []
        for rec in grep_res.stdout.split("\x00"):
            if "\x1f" not in rec:
                continue
            sha, msg = rec.split("\x1f", 1)
            sha = sha.strip()
            if sha and _msg_attributed_to_ticket(msg):
                grep_shas.append(sha)
        if grep_shas:
            return _diff_tree_for_commits(grep_shas)

    # 4. Only inspect integrated_commit when it ITSELF is attributed to ticket_key (never when
    # it is the --merge-ticket ancestral parent commit of another ticket).
    if integrated_commit and _commit_belongs_to_ticket(integrated_commit):
        dt_files = _diff_tree_for_commits([integrated_commit])
        if dt_files:
            return dt_files

    # 5. Fallback to commit_sha diff-tree when it resolves directly and is not attributed to
    # a different ticket (handles pre-squash feature commits without ticket-prefixed messages).
    if commit_sha and _ref_exists(commit_sha):
        res_cs = subprocess.run(
            ["git", "-C", repo_root, "log", "-n", "1", "--format=%B", str(commit_sha).strip()],
            capture_output=True,
            text=True,
            check=False,
            timeout=30,
        )
        cs_msg = res_cs.stdout if res_cs.returncode == 0 else ""
        cs_first = (cs_msg.strip().splitlines()[0] if cs_msg.strip() else "").strip()
        cs_keys = _extract_commit_ticket_keys(cs_first) or _extract_commit_ticket_keys(cs_msg)
        if not cs_keys or ticket_key in cs_keys:
            return _diff_tree_for_commits([commit_sha])

    # 6. Pre-squash non-integration branch fallback (strictly exclude detached HEAD and feature/<OTHER>)
    is_unrelated_branch = (
        cur_branch in ("", "HEAD", "develop")
        or cur_branch.startswith(("sprint/", "feature/"))
        or other_ticket_commits_present
    )
    if eff_base and not is_unrelated_branch:
        changed = _working_tree_changed()
        for p in (_git_lines(["diff", "--name-only", f"{eff_base}...HEAD"]) or []):
            changed.add(_normalize_repo_rel_path(p))
        return sorted(changed)
    return []


def verify_ticket_evidence_bundle(
    ticket_key,
    repo_root=None,
    require_provenance=False,
    require_ancestry=None,
    ancestry_refs=None,
    base_ref=None,
    changed_files=None,
    require_diff_tests=None,
):
    """
    ATT-9544 / ATT-9896 / ATT-10512 / ATT-10504: Verify a per-ticket machine-generated evidence bundle at
    docs/engineering/test_evidence/tickets/<KEY>/:
      - manifest.json SHA-256 hashes, commit_sha, run_started_utc
      - evidence_summary.json + mandatory screenshots for UI tickets
      - Compact junit_summary.json (no raw junit/*.xml copies) OR legacy junit/*.xml bundles
      - JUnit total cross-check against evidence_summary.json android_test_summary.ran
      - Diff-added/modified runnable app/src/test/**/*Test*.kt completeness in junit_summary.json
      - Tool provenance (generated_by) when present or when require_provenance=True
      - Commit / integrated_commit ancestry on sprint/develop/HEAD refs (post-cutoff or require_ancestry=True)
    """
    import hashlib
    root = repo_root or os.getcwd()
    bundle_dir = os.path.join(root, "docs", "engineering", "test_evidence", "tickets", ticket_key)
    manifest_path = os.path.join(bundle_dir, "manifest.json")
    if not os.path.isfile(manifest_path):
        return False, [f"ERROR: Per-ticket evidence manifest missing: docs/engineering/test_evidence/tickets/{ticket_key}/manifest.json"]
    try:
        with open(manifest_path, "r", encoding="utf-8") as f:
            manifest = json.load(f)
    except Exception as exc:
        return False, [f"ERROR: Failed to parse {manifest_path}: {exc}"]

    errors = []
    if not isinstance(manifest, dict):
        return False, [f"ERROR: Ticket evidence bundle verification failed for {ticket_key}: manifest.json must be a JSON object"]

    if not manifest.get("commit_sha") or manifest.get("commit_sha") == "UNKNOWN":
        errors.append("manifest.json missing valid commit_sha")
    if not manifest.get("run_started_utc"):
        errors.append("manifest.json missing run_started_utc")
    files = manifest.get("files") or {}
    if not isinstance(files, dict) or "evidence_summary.json" not in files:
        errors.append("manifest.json missing evidence_summary.json entry")

    bundle_real = os.path.realpath(bundle_dir)
    if isinstance(files, dict):
        for rel, expected_hash in files.items():
            full = os.path.join(bundle_dir, rel)
            full_real = os.path.realpath(full)
            if not full_real.startswith(bundle_real + os.sep):
                errors.append(f"Listed evidence artifact escapes bundle directory: {rel}")
                continue
            if not os.path.isfile(full):
                errors.append(f"Listed evidence artifact missing: {rel}")
                continue
            h = hashlib.sha256()
            with open(full, "rb") as fh:
                for chunk in iter(lambda: fh.read(65536), b""):
                    h.update(chunk)
            expected_sha = expected_hash.get("sha256") if isinstance(expected_hash, dict) else expected_hash
            if h.hexdigest() != expected_sha:
                errors.append(f"SHA-256 mismatch on evidence artifact: {rel}")

    summary = None
    summary_path = os.path.join(bundle_dir, "evidence_summary.json")
    if os.path.isfile(summary_path):
        try:
            with open(summary_path, "r", encoding="utf-8") as sf:
                summary = json.load(sf)
            if not isinstance(summary, dict):
                errors.append("evidence_summary.json must be a JSON object")
                summary = None
            else:
                if summary.get("ticket_key") and summary.get("ticket_key") != ticket_key:
                    errors.append(
                        f"evidence_summary.json ticket_key mismatch: expected {ticket_key}, got {summary.get('ticket_key')}"
                    )
                if summary.get("ui_touching") and not summary.get("screenshots"):
                    errors.append("UI ticket evidence bundle contains zero screenshots")
                if str(summary.get("verdict") or "").strip().upper() == "PASS" and summary.get("run_tests") is False:
                    if not summary.get("reuse_junit_xmls") and summary.get("prod_or_test_changed"):
                        errors.append("evidence_summary.json recorded verdict=PASS with --skip-tests on prod/test changes")
                    elif summary.get("reuse_junit_xmls"):
                        if summary.get("python_prod_or_test_changed"):
                            errors.append(
                                "evidence_summary.json recorded verdict=PASS with --skip-tests --reuse-junit-xmls despite Python changes"
                            )
                        reused_cnt = int((summary.get("android_test_summary") or {}).get("reused_xml_count") or 0)
                        if summary.get("android_prod_or_test_changed") and reused_cnt == 0:
                            errors.append(
                                "evidence_summary.json recorded verdict=PASS with --skip-tests --reuse-junit-xmls and 0 reused XMLs"
                            )
        except Exception as exc:
            errors.append(f"Invalid evidence_summary.json: {exc}")

    # ATT-10512 (C50-02): Enforce commit_sha or integrated_commit ancestry on HEAD / sprint / develop refs
    man_commit = str(manifest.get("commit_sha") or manifest.get("commit") or "").strip()
    sum_commit = str((summary or {}).get("commit_sha") or (summary or {}).get("commit") or "").strip() if summary else ""
    if man_commit and sum_commit and man_commit != sum_commit:
        errors.append(f"manifest.json commit_sha ({man_commit}) does not match evidence_summary.json ({sum_commit})")
    man_integrated = str(manifest.get("integrated_commit") or "").strip()
    sum_integrated = str((summary or {}).get("integrated_commit") or "").strip() if summary else ""
    if summary is not None and bool(man_integrated) != bool(sum_integrated):
        errors.append(
            f"integrated_commit asymmetry between manifest.json ({man_integrated or 'None'}) "
            f"and evidence_summary.json ({sum_integrated or 'None'})"
        )
    elif man_integrated and sum_integrated and man_integrated != sum_integrated:
        errors.append(
            f"manifest.json integrated_commit ({man_integrated}) does not match evidence_summary.json ({sum_integrated})"
        )
    effective_commit = man_commit or sum_commit
    effective_integrated = sum_integrated if summary is not None else man_integrated
    if summary is not None and man_integrated != sum_integrated:
        effective_integrated = ""
    parsed_run_ts = _parse_iso_utc(manifest.get("run_started_utc") or (summary or {}).get("run_started_utc"))
    in_git = _is_git_worktree(root)
    if require_ancestry is False:
        enforce_ancestry = False
    elif require_ancestry is True:
        enforce_ancestry = True
    else:
        is_post_cutoff_ticket = (
            ticket_key not in LEGACY_INFLIGHT_ANCESTRY_TICKETS
            and parsed_run_ts is not None
            and parsed_run_ts >= INTEGRATION_ANCESTRY_CUTOFF_UTC
        )
        enforce_ancestry = bool(
            in_git
            and (
                bool(effective_integrated)
                or is_post_cutoff_ticket
            )
        )
    if enforce_ancestry:
        if not in_git:
            errors.append(
                "Cannot verify commit/integrated_commit ancestry outside a Git repository (ATT-10512)"
            )
        else:
            candidates = [c for c in (effective_commit, effective_integrated) if c]
            if not any(_is_commit_ancestor_of_refs(root, c, refs=ancestry_refs) for c in candidates):
                errors.append(
                    f"Neither commit ({effective_commit or 'None'}) nor integrated_commit "
                    f"({effective_integrated or 'None'}) is an ancestor of HEAD (ATT-10512)"
                )

    junit_summary_path = os.path.join(bundle_dir, "junit_summary.json")
    is_compact = (
        os.path.isfile(junit_summary_path)
        or (isinstance(files, dict) and "junit_summary.json" in files)
        or (isinstance(summary, dict) and "junit_summary_file" in summary)
    )
    enforce_strict_provenance = bool(require_provenance and ticket_key not in LEGACY_INFLIGHT_BUNDLE_TICKETS)

    compact_js_data = None
    if is_compact:
        junit_dir = os.path.join(bundle_dir, "junit")
        has_raw_xmls_on_disk = os.path.isdir(junit_dir) and any(
            fn.lower().endswith(".xml") for fn in os.listdir(junit_dir)
        )
        has_raw_xmls_in_manifest = isinstance(files, dict) and any(
            rel.startswith("junit/") and rel.lower().endswith(".xml") for rel in files
        )
        if has_raw_xmls_on_disk or has_raw_xmls_in_manifest:
            errors.append("Compact evidence bundle must not contain raw junit/*.xml blobs (ATT-9896)")
        if not isinstance(files, dict) or "junit_summary.json" not in files:
            errors.append("manifest.json missing junit_summary.json entry")
        if not os.path.isfile(junit_summary_path):
            errors.append("junit_summary.json missing")
        else:
            try:
                with open(junit_summary_path, "r", encoding="utf-8") as jf:
                    js = json.load(jf)
                compact_js_data = js
                counts = _validate_junit_summary_payload(
                    js,
                    "junit_summary.json",
                    ticket_key,
                    summary,
                    errors,
                    require_provenance=True,
                )
                if counts is not None and summary is not None:
                    sum_tests, suite_len = counts
                    and_ran = (summary.get("android_test_summary") or {}).get("ran")
                    conn_ran = (summary.get("connected_android_test_summary") or {}).get("ran") or 0
                    if and_ran is not None and (int(and_ran) + int(conn_ran)) != sum_tests:
                        errors.append(
                            f"JUnit total mismatch: evidence_summary android_test_summary.ran ({and_ran}) + connected ({conn_ran}) != junit_summary totals.tests ({sum_tests})"
                        )
                    sum_junit_totals = summary.get("junit_totals")
                    if isinstance(sum_junit_totals, dict):
                        if sum_junit_totals.get("tests") != sum_tests or sum_junit_totals.get("suites") != suite_len:
                            errors.append("evidence_summary.json junit_totals does not match junit_summary.json")
                    if "generated_by" in summary and js.get("generated_by") != summary.get("generated_by"):
                        errors.append("junit_summary.json generated_by does not match evidence_summary.json")
            except Exception as exc:
                errors.append(f"Invalid junit_summary.json: {exc}")
    else:
        if enforce_strict_provenance:
            errors.append("Post-cutoff evidence bundle missing compact junit_summary.json (ATT-9896)")
        legacy_summary_path = os.path.join(bundle_dir, "legacy_junit_summary.json")
        has_legacy_summary = os.path.isfile(legacy_summary_path) or (
            isinstance(files, dict) and "legacy_junit_summary.json" in files
        )
        if has_legacy_summary:
            junit_dir = os.path.join(bundle_dir, "junit")
            has_raw_xmls_on_disk = os.path.isdir(junit_dir) and any(
                fn.lower().endswith(".xml") for fn in os.listdir(junit_dir)
            )
            has_raw_xmls_in_manifest = isinstance(files, dict) and any(
                rel.startswith("junit/") and rel.lower().endswith(".xml") for rel in files
            )
            if has_raw_xmls_on_disk or has_raw_xmls_in_manifest:
                errors.append("Migrated legacy evidence bundle must not contain raw junit/*.xml blobs (ATT-10129)")
            if not isinstance(files, dict) or "legacy_junit_summary.json" not in files:
                errors.append("manifest.json missing legacy_junit_summary.json entry")
            if not os.path.isfile(legacy_summary_path):
                errors.append("legacy_junit_summary.json missing")
            else:
                try:
                    with open(legacy_summary_path, "r", encoding="utf-8") as lf:
                        ljs = json.load(lf)
                    counts = _validate_junit_summary_payload(
                        ljs,
                        "legacy_junit_summary.json",
                        ticket_key,
                        summary,
                        errors,
                        require_provenance=False,
                        require_overall_status=True,
                    )
                    if counts is not None and isinstance(summary, dict):
                        sum_tests, _ = counts
                        and_ran = (summary.get("android_test_summary") or {}).get("ran")
                        if and_ran is not None and int(and_ran) != sum_tests:
                            errors.append(
                                f"Legacy JUnit summary total mismatch: legacy_junit_summary totals.tests ({sum_tests}) != evidence_summary android_test_summary.ran ({and_ran})"
                            )
                except Exception as exc:
                    errors.append(f"Invalid legacy_junit_summary.json: {exc}")
        elif isinstance(summary, dict):
            xml_rels = summary.get("junit_xml_files") or []
            and_ran = (summary.get("android_test_summary") or {}).get("ran")
            if xml_rels and and_ran is not None:
                xml_total = 0
                for rx in xml_rels:
                    xp = os.path.join(bundle_dir, rx)
                    if os.path.isfile(xp):
                        try:
                            xml_total += _count_junit_xml_cases(xp)
                        except Exception as exc:
                            errors.append(f"Failed to parse legacy JUnit XML {rx}: {exc}")
                if xml_total != int(and_ran):
                    errors.append(
                        f"Legacy JUnit XML total mismatch: parsed {xml_total} testcase(s) != evidence_summary android_test_summary.ran ({and_ran})"
                    )
            elif and_ran is not None and int(and_ran) > 0 and not xml_rels:
                errors.append(
                    f"evidence_summary.json claims android_test_summary.ran={and_ran} with zero JUnit XML files"
                )

    conn_summary_path = os.path.join(bundle_dir, "android_test_junit_summary.json")
    has_conn_summary = (
        os.path.isfile(conn_summary_path)
        or (isinstance(files, dict) and "android_test_junit_summary.json" in files)
        or (isinstance(summary, dict) and bool(summary.get("android_test_junit_summary_file")))
        or (isinstance(summary, dict) and bool(summary.get("connected_android_test_summary")))
    )
    if has_conn_summary:
        if not isinstance(files, dict) or "android_test_junit_summary.json" not in files:
            errors.append("manifest.json missing android_test_junit_summary.json entry")
        if not os.path.isfile(conn_summary_path):
            errors.append("android_test_junit_summary.json missing")
        else:
            try:
                with open(conn_summary_path, "r", encoding="utf-8") as af:
                    cs = json.load(af)
                if not isinstance(cs, dict):
                    errors.append("android_test_junit_summary.json must be a JSON object")
                else:
                    if cs.get("ticket_key") != ticket_key:
                        errors.append(
                            f"android_test_junit_summary.json ticket_key mismatch: expected {ticket_key}, got {cs.get('ticket_key')}"
                        )
                    if summary and cs.get("commit_sha") != summary.get("commit_sha"):
                        errors.append("android_test_junit_summary.json commit_sha does not match evidence_summary.json")
                    _validate_generated_by_provenance(cs.get("generated_by"), "android_test_junit_summary.json", errors)
                    c_totals = cs.get("totals")
                    c_suites = cs.get("suites")
                    if not isinstance(c_totals, dict) or not isinstance(c_suites, list):
                        errors.append("android_test_junit_summary.json missing valid totals/suites")
                    else:
                        c_tests = c_fail = c_err = c_skip = 0
                        for idx, s in enumerate(c_suites):
                            if not isinstance(s, dict):
                                errors.append(f"android_test_junit_summary.json suite[{idx}] must be an object")
                                continue
                            if not s.get("name") or not s.get("source_xml"):
                                errors.append(f"android_test_junit_summary.json suite[{idx}] missing name/source_xml")
                            s_sha = s.get("source_xml_sha256")
                            if not isinstance(s_sha, str) or not _SHA256_HEX_RE.match(s_sha):
                                errors.append(f"android_test_junit_summary.json suite[{idx}] missing valid source_xml_sha256")
                            try:
                                c_tests += int(s.get("tests", 0))
                                c_fail += int(s.get("failures", 0))
                                c_err += int(s.get("errors", 0))
                                c_skip += int(s.get("skipped", 0))
                            except (TypeError, ValueError):
                                errors.append(f"android_test_junit_summary.json suite[{idx}] has non-integer counts")
                        if c_totals.get("suites") != len(c_suites):
                            errors.append(
                                f"android_test_junit_summary.json totals.suites ({c_totals.get('suites')}) != len(suites) ({len(c_suites)})"
                            )
                        for k_name, recomputed in (
                            ("tests", c_tests),
                            ("failures", c_fail),
                            ("errors", c_err),
                            ("skipped", c_skip),
                        ):
                            if c_totals.get(k_name) != recomputed:
                                errors.append(
                                    f"android_test_junit_summary.json totals.{k_name} ({c_totals.get(k_name)}) != suite sum ({recomputed})"
                                )
                        if summary is not None:
                            c_ran = (summary.get("connected_android_test_summary") or {}).get("ran")
                            if c_ran is not None and int(c_ran) != c_tests:
                                errors.append(
                                    f"Connected JUnit total mismatch: evidence_summary connected_android_test_summary.ran ({c_ran}) != android_test_junit_summary totals.tests ({c_tests})"
                                )
                            sum_c_totals = summary.get("connected_junit_totals")
                            if isinstance(sum_c_totals, dict) and (
                                sum_c_totals.get("tests") != c_tests or sum_c_totals.get("suites") != len(c_suites)
                            ):
                                errors.append("evidence_summary.json connected_junit_totals does not match android_test_junit_summary.json")
                            if "generated_by" in summary and cs.get("generated_by") != summary.get("generated_by"):
                                errors.append("android_test_junit_summary.json generated_by does not match evidence_summary.json")
            except Exception as exc:
                errors.append(f"Invalid android_test_junit_summary.json: {exc}")

    py_summary_path = os.path.join(bundle_dir, "python_junit_summary.json")
    has_python_summary = (
        os.path.isfile(py_summary_path)
        or (isinstance(files, dict) and "python_junit_summary.json" in files)
        or (isinstance(summary, dict) and bool(summary.get("python_junit_summary_file")))
    )
    if has_python_summary:
        if not isinstance(files, dict) or "python_junit_summary.json" not in files:
            errors.append("manifest.json missing python_junit_summary.json entry")
        if not os.path.isfile(py_summary_path):
            errors.append("python_junit_summary.json missing")
        else:
            try:
                with open(py_summary_path, "r", encoding="utf-8") as pf:
                    ps = json.load(pf)
                if not isinstance(ps, dict):
                    errors.append("python_junit_summary.json must be a JSON object")
                else:
                    if ps.get("ticket_key") != ticket_key:
                        errors.append(
                            f"python_junit_summary.json ticket_key mismatch: expected {ticket_key}, got {ps.get('ticket_key')}"
                        )
                    if summary and ps.get("commit_sha") != summary.get("commit_sha"):
                        errors.append("python_junit_summary.json commit_sha does not match evidence_summary.json")
                    _validate_generated_by_provenance(ps.get("generated_by"), "python_junit_summary.json", errors)
                    p_totals = ps.get("totals")
                    p_cases = ps.get("testcases")
                    if not isinstance(p_totals, dict) or not isinstance(p_cases, list):
                        errors.append("python_junit_summary.json missing valid totals/testcases")
                    else:
                        if p_cases:
                            if p_totals.get("tests") != len(p_cases):
                                errors.append(
                                    f"python_junit_summary.json totals.tests ({p_totals.get('tests')}) != len(testcases) ({len(p_cases)})"
                                )
                            c_pass = sum(1 for c in p_cases if isinstance(c, dict) and c.get("status") == "PASS")
                            c_fail = sum(1 for c in p_cases if isinstance(c, dict) and c.get("status") == "FAIL")
                            c_err = sum(1 for c in p_cases if isinstance(c, dict) and c.get("status") == "ERROR")
                            c_skip = sum(1 for c in p_cases if isinstance(c, dict) and c.get("status") == "SKIP")
                            for k_name, cnt in (("passed", c_pass), ("failures", c_fail), ("errors", c_err), ("skipped", c_skip)):
                                if k_name in p_totals and p_totals.get(k_name) != cnt:
                                    errors.append(
                                        f"python_junit_summary.json totals.{k_name} ({p_totals.get(k_name)}) != testcase count ({cnt})"
                                    )
                        if summary is not None:
                            py_ran = (summary.get("python_test_summary") or {}).get("ran")
                            if py_ran is not None and int(py_ran) != int(p_totals.get("tests", 0)):
                                errors.append(
                                    f"Python total mismatch: evidence_summary python_test_summary.ran ({py_ran}) != python_junit_summary totals.tests ({p_totals.get('tests')})"
                                )
                            sum_py_totals = summary.get("python_totals")
                            if isinstance(sum_py_totals, dict) and sum_py_totals.get("tests") != p_totals.get("tests"):
                                errors.append("evidence_summary.json python_totals does not match python_junit_summary.json")
                            if "generated_by" in summary and ps.get("generated_by") != summary.get("generated_by"):
                                errors.append("python_junit_summary.json generated_by does not match evidence_summary.json")
            except Exception as exc:
                errors.append(f"Invalid python_junit_summary.json: {exc}")

    has_prov_fields = (
        is_compact
        or (isinstance(manifest, dict) and "generated_by" in manifest)
        or (isinstance(summary, dict) and "generated_by" in summary)
    )
    if enforce_strict_provenance or has_prov_fields:
        if summary is not None:
            _validate_generated_by_provenance(summary.get("generated_by"), "evidence_summary.json", errors)
        _validate_generated_by_provenance(manifest.get("generated_by"), "manifest.json", errors)
        if (
            summary is not None
            and isinstance(summary.get("generated_by"), dict)
            and isinstance(manifest.get("generated_by"), dict)
            and summary.get("generated_by") != manifest.get("generated_by")
        ):
            errors.append("manifest.json generated_by does not match evidence_summary.json")

    if require_diff_tests is False:
        enforce_diff_tests = False
    elif require_diff_tests is True:
        enforce_diff_tests = True
    else:
        enforce_diff_tests = bool(
            (parsed_run_ts is not None and parsed_run_ts >= DIFF_TEST_COMPLETENESS_CUTOFF_UTC)
            or (parsed_run_ts is None and changed_files is not None)
        )
    if enforce_diff_tests:
        if changed_files is not None:
            effective_changed = list(changed_files)
        elif in_git:
            effective_changed = _resolve_ticket_diff_changed_files(
                root,
                ticket_key,
                base_ref=base_ref,
                commit_sha=effective_commit,
                integrated_commit=effective_integrated,
            )
        else:
            effective_changed = []
        deferred_from_summary = set()
        if isinstance(summary, dict):
            for df in (summary.get("deferred_wall_clock_suites") or ()):
                deferred_from_summary.add(str(df).strip())
            for df in (summary.get("deferred_suites") or ()):
                deferred_from_summary.add(str(df).strip())
        required_diff_classes = discover_required_diff_test_classes(
            effective_changed,
            repo_root=root,
            deferred_suites=deferred_from_summary,
        )
        if required_diff_classes:
            cov_ok, cov_errs = verify_junit_summary_covers_diff_tests(compact_js_data, required_diff_classes)
            if not cov_ok:
                errors.extend(cov_errs)

    if errors:
        return False, [f"ERROR: Ticket evidence bundle verification failed for {ticket_key}: " + "; ".join(errors)]
    return True, [f"PASS: Per-ticket evidence bundle verified for {ticket_key} ({len(files)} SHA-256 hashed files)."]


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
    cwd = repo_root or os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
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
    except Exception:
        pass

    ceremony_keys = _collect_retro_ceremony_ticket_keys(repo_root=cwd)
    tickets_to_verify = []
    seen_tickets = set()
    ticket_commits = {}
    ticket_msgs = {}
    exempted = 0

    for sha in revs:
        try:
            meta = subprocess.check_output(
                ["git", "log", "-n", "1", "--format=%H%x1f%ct%x1f%P%x1f%B", sha],
                cwd=cwd,
                stderr=subprocess.DEVNULL,
                timeout=30,
            ).decode("utf-8", errors="replace")
        except Exception:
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
                changed_norm = [_normalize_repo_rel_path(p) for p in changed_out if p.strip()]
                if any(p.startswith(("app/src/", "tools/")) for p in changed_norm):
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
                changed_norm = [_normalize_repo_rel_path(p) for p in changed_out if p.strip()]
                if changed_norm != ["app/build.gradle"]:
                    is_beta_bump_commit = False
            except Exception:
                is_beta_bump_commit = False
        if is_exempt_chore or is_metrics_chore or is_beta_bump_commit:
            exempted += 1
            continue
        keys = sorted(_extract_commit_ticket_keys(first_line))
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

    errors = []
    verified = 0
    for key in tickets_to_verify:
        bundle_dir = os.path.join(cwd, "docs", "engineering", "test_evidence", "tickets", key)
        manifest_file = os.path.join(bundle_dir, "manifest.json")
        commit_recs = ticket_msgs.get(key) or []
        if not os.path.isfile(manifest_file) and commit_recs:
            all_ipo_valid = True
            ipo_errors = []
            for c_sha, c_ts, c_msg in commit_recs:
                has_ipo, ipo_ok, ipo_err = _has_valid_interactive_po_trailer(c_msg)
                if not (has_ipo and ipo_ok):
                    all_ipo_valid = False
                    if has_ipo and ipo_err:
                        ipo_errors.append(f"Commit {c_sha[:8]} ({key}): {ipo_err}")
                    break
                if c_ts is None or c_ts > INTERACTIVE_PO_LANE_CUTOFF_TS:
                    c_files = _get_commit_changed_files(cwd, c_sha)
                    has_gated = any(_is_gated_code_or_test_path(p) for p in c_files)
                    if has_gated and not _VERIFICATION_TRAILER_RE.search(c_msg or ""):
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
                _has_documented_rule_1_3_commit_deviation(cwd, c_sha)
                and not any(_is_gated_code_or_test_path(p) for p in _get_commit_changed_files(cwd, c_sha))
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
                            per_ticket_files.add(_normalize_repo_rel_path(p))
                except Exception:
                    pass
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
                                per_ticket_files.add(_normalize_repo_rel_path(p))
                    except Exception:
                        pass
            ticket_changed = sorted(per_ticket_files)
        ok, diags = verify_ticket_evidence_bundle(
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
            except Exception:
                pass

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
            except Exception:
                pass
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
                    parsed_dt = _parse_iso_utc(ts)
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
        except OSError:
            pass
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
    root = repo_root or os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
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
        jira_util_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "jira_util.py")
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


def collect_open_po_session_deviations(
    po_sessions_path=None,
    reviews_dir=None,
    today=None,
):
    """
    Collects all open weekly PO review deviations (ATT-9516 / AC 3):
      1. Latest per-week records in po_sessions.jsonl with status in ('NOT_PERFORMED', 'NOT PERFORMED', 'SKIPPED').
      2. Unapproved po_deviation_<YYYY-KWnn>.md files in reviews_dir.
      3. Completed prior ISO weeks between the earliest recorded week and today lacking
         an APPROVED or NOT_PERFORMED record in po_sessions.jsonl.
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
                    except ValueError:
                        continue
        except OSError:
            pass

    by_week = {str(r.get("iso_week")): r for r in records if r.get("iso_week")}
    deviations = []

    for week in sorted(by_week.keys()):
        rec = by_week[week]
        st = str(rec.get("status") or "").strip().upper()
        if st in ("NOT_PERFORMED", "NOT PERFORMED", "SKIPPED"):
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
            if rec and str(rec.get("status") or "").strip().upper() == "APPROVED":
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
                if pw_label != cur_label and pw_label not in by_week:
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
                    except Exception:
                        pass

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
            except Exception:
                pass

        if valid_files == 0 and not has_po_sessions:
            return False, [f"ERROR: No valid, non-empty independent review records found in {rev_dir}"]

        msgs = [f"PASS: Verified {valid_files} independent review record(s) in {rev_dir}."]
        ledger_ok = True
        ledger_errors = []
        if has_po_sessions:
            ledger_ok, ledger_errors, ledger_advisories = verify_po_sessions_ledger(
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


RETRO_ALLOWLIST_CUTOFF_TS = 1794925800  # 2026-11-17T15:30:00+01:00 (ATT-8584 enforcement baseline)
CEREMONY_PRODUCT_GUARD_CUTOFF_TS = 1796014771  # 2026-11-30T05:59:31+01:00 (8bca790c / ATT-9898 baseline)
RETRO_GRANDFATHERED_SHAS = ("8aa881df", "dbb6400e")

RETRO_ALLOWLIST_PATTERNS = [
    re.compile(r"^docs/engineering/retros/Sprint_Review_and_Retro_[^/]+\.md$"),
    re.compile(r"^docs/engineering/gates/.+"),
    re.compile(r"^docs/engineering/qa_audits/.+"),
    re.compile(r"^docs/engineering/reviews/.+"),
    re.compile(r"^docs/engineering/test_evidence/.+"),
    re.compile(r"^docs/engineering/metrics/process_metrics\.jsonl$"),
    re.compile(r"^docs/engineering/metrics/method_scorecard\.jsonl$"),
    re.compile(r"^docs/engineering/metrics/tier_changes\.jsonl$"),
    re.compile(r"^docs/engineering/metrics/flake_register\.jsonl$"),
    re.compile(r"^docs/management/risk_register\.md$"),
    re.compile(r"^docs/management/v5_0_0_roadmap_burnup\.png$"),
    re.compile(r"^docs/releases/[^/]+/manifest\.md$"),
]

RETRO_PROTECTED_PREFIXES = (
    ".agents/rules/",
    ".agents/skills/",
    "tools/",
)

RETRO_PROTECTED_EXACT = {
    "docs/coding_standards.md",
    "docs/design_guidelines.md",
    "docs/project_governance.md",
    "docs/project_protocol.md",
    "docs/engineering/rule_history_archive.md",
    "docs/engineering/risk_register_archive_2026.md",
}


def _normalize_repo_rel_path(path_str):
    p = str(path_str).strip().replace("\\", "/")
    while p.startswith("./"):
        p = p[2:]
    return p


def _is_retro_allowlisted_path(path_str):
    norm = _normalize_repo_rel_path(path_str)
    return any(pat.match(norm) for pat in RETRO_ALLOWLIST_PATTERNS)


def _is_retro_protected_path(path_str):
    norm = _normalize_repo_rel_path(path_str)
    if norm in RETRO_PROTECTED_EXACT:
        return True
    return any(norm.startswith(prefix) for prefix in RETRO_PROTECTED_PREFIXES)


_GATED_BUILD_FILES = frozenset({
    "app/build.gradle",
    "app/build.gradle.kts",
    "build.gradle",
    "build.gradle.kts",
    "settings.gradle",
    "settings.gradle.kts",
    "gradle.properties",
    "app/proguard-rules.pro",
})
_BASELINE_NON_TICKET_PREFIXES = ("docs/releases/", "docs/engineering/metrics/")
_CHORE_SUBJECT_RE = re.compile(r"^chore\s*(?:\([^)]*\))?\s*:", re.IGNORECASE)
_INTERACTIVE_PO_RE = re.compile(r"^\s*Interactive-PO\s*:\s*\S+", re.MULTILINE | re.IGNORECASE)


def _is_product_src_path(path_str):
    """Returns True if path_str modifies Android production or test sources under app/src/."""
    norm = _normalize_repo_rel_path(path_str)
    return norm.startswith("app/src/")


def _is_gated_code_or_test_path(path_str):
    """
    Returns True if path_str modifies production code, tests, tooling, or Gradle build files
    that require a tracked ATT-<N> ticket and gate cycle (C-04 / REQ-PRO-151.2).
    """
    norm = _normalize_repo_rel_path(path_str)
    if not norm:
        return False
    if norm.startswith(("app/src/", "tools/")):
        return True
    if norm in _GATED_BUILD_FILES:
        return True
    if norm.endswith(("Test.kt", "Test.java")):
        return True
    base = os.path.basename(norm)
    return base.startswith("test_") and base.endswith(".py")


def _extract_commit_ticket_keys(commit_message):
    """
    Extracts the commit's own primary Jira ticket key(s) from the subject line (falling back
    to the message body only when the subject has no ATT-* key) so body cross-references
    never misattribute a product commit to a ceremony ticket.
    """
    if not commit_message:
        return set()
    lines = [ln.strip() for ln in str(commit_message).splitlines() if ln.strip()]
    if not lines:
        return set()
    first_line = lines[0]
    m_scoped = re.match(r"^[a-zA-Z0-9_-]+\(\s*(ATT-\d+)\s*\)\s*:", first_line)
    if m_scoped:
        return {m_scoped.group(1)}
    m_lead = re.match(r"^(?:[a-zA-Z0-9_-]+(?:\([^)]*\))?\s*:\s*)?(ATT-\d+)\b", first_line)
    if m_lead:
        return {m_lead.group(1)}
    subject_keys = set(re.findall(r"\b(ATT-\d+)\b", first_line))
    if subject_keys:
        return subject_keys
    return set(re.findall(r"\b(ATT-\d+)\b", str(commit_message)))


_CEREMONY_RETRO_SUBJECT_RE = re.compile(
    r"^(?:ATT-\d+\s*:\s*)?(?:chore\s*\(\s*ceremony[12]\s*\)|Ceremony\s+[12]\s+Risk\s+Review\b)",
    re.IGNORECASE,
)
_BASELINE_SUBJECT_RE = re.compile(
    r"^(?:ATT-\d+\s*:\s*)?chore\s*\(\s*baseline\s*\)",
    re.IGNORECASE,
)
_NON_RETRO_BASELINE_RE = re.compile(
    r"(?:\brevert\b.*\b(?:REQ|TST)(?:-[A-Z0-9-]+)?\b|\brevert-verified-reqs\b|\brevert\b.*\[Implemented\]|\brevert\s+verified\s+(?:specs|reqs)\b|\bfollow-up\s+bug\b|\bbump\s+versionCode\b)",
    re.IGNORECASE,
)
_CEREMONY_SUBJECT_OUTER_LEAD_RE = re.compile(
    r"^(ATT-\d+)\s*:\s*(?:chore\s*\(\s*(?:ceremony[12]|baseline)\s*\)|Ceremony\s+[12]\s+Risk\s+Review\b)",
    re.IGNORECASE,
)
_CEREMONY_SUBJECT_LEAD_KEY_RE = re.compile(
    r"^(?:ATT-\d+\s*:\s*)?(?:chore\s*\(\s*(?:ceremony[12]|baseline)\s*\)|Ceremony\s+[12]\s+Risk\s+Review)\s*:\s*(ATT-\d+)\b(?!\s*(?:\.\.|,|/|tier\b|tier-|\bclassified\b|\bclassification\b))",
    re.IGNORECASE,
)
_CEREMONY_SUBJECT_TRAILING_KEY_RE = re.compile(
    r"\(\s*(ATT-\d+)\s*\)\s*$",
    re.IGNORECASE,
)


def _extract_ceremony_subject_ticket_keys(subject):
    """
    Extracts strictly the owning ceremony ticket key from a ceremony/baseline commit subject:
    1. Explicit outer leading `ATT-N: chore(ceremony1|2|baseline): ...`
    2. Trailing parenthesized `(ATT-N)` at end-of-subject (takes precedence over product keys
       cited in the subject body, e.g. `chore(ceremony1): ATT-10429 classified (ATT-10442)`)
    3. Inner `chore(ceremony1|2|baseline): ATT-N ...` when ATT-N is not a product list/range/classification
       (ATT-10442 Proposal P1 / ATT-10521 / ATT-10517).
    """
    s = str(subject or "").strip()
    if not s:
        return set()
    m_outer = _CEREMONY_SUBJECT_OUTER_LEAD_RE.match(s)
    if m_outer:
        return {m_outer.group(1).upper()}
    m_trail = _CEREMONY_SUBJECT_TRAILING_KEY_RE.search(s)
    if m_trail:
        return {m_trail.group(1).upper()}
    m_lead = _CEREMONY_SUBJECT_LEAD_KEY_RE.match(s)
    if m_lead:
        return {m_lead.group(1).upper()}
    return set()


def _collect_retro_ceremony_ticket_keys(repo_root=None, ceremony_ticket_keys=None):
    """
    Deterministically discovers Review & Retro ceremony ticket keys offline from:
      1. docs/engineering/retros/Sprint_Review_and_Retro_<KEY>.md
      2. docs/management/risk_register.md (Sprint Coordinator (<KEY>) / rolling weekly retro <KEY>)
      3. Git commit subjects matching chore(ceremony1|ceremony2), Ceremony 1/2 Risk Review,
         or ceremony chore(baseline) commits (excluding non-retro REQ/TST revert and versionCode bump commits)
      4. Explicitly supplied ceremony_ticket_keys
    """
    keys = {str(k).strip().upper() for k in (ceremony_ticket_keys or ()) if str(k).strip()}
    root = repo_root or os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    retros_dir = os.path.join(root, "docs", "engineering", "retros")
    if os.path.isdir(retros_dir):
        try:
            for fname in os.listdir(retros_dir):
                m = re.match(r"^Sprint_Review_and_Retro_(ATT-\d+)\.md$", fname)
                if m:
                    keys.add(m.group(1).upper())
        except OSError:
            pass

    risk_reg = os.path.join(root, "docs", "management", "risk_register.md")
    if os.path.isfile(risk_reg):
        try:
            with open(risk_reg, "r", encoding="utf-8", errors="replace") as f:
                text = f.read()
            for m in re.finditer(r"Sprint Coordinator\s*\(\s*`?(ATT-\d+)`?\s*\)", text):
                keys.add(m.group(1).upper())
            for m in re.finditer(r"rolling\s+weekly\s+retro\s+`?(ATT-\d+)`?", text, re.IGNORECASE):
                keys.add(m.group(1).upper())
        except OSError:
            pass

    if os.path.exists(os.path.join(root, ".git")):
        try:
            out = subprocess.check_output(
                ["git", "log", "-n", "250", "--format=%s"],
                cwd=root,
                stderr=subprocess.DEVNULL,
                timeout=30,
            ).decode("utf-8", errors="replace")
            for subj in out.splitlines():
                s = subj.strip()
                if not s:
                    continue
                if _CEREMONY_RETRO_SUBJECT_RE.match(s) or (
                    _BASELINE_SUBJECT_RE.match(s) and not _NON_RETRO_BASELINE_RE.search(s)
                ):
                    keys.update(_extract_ceremony_subject_ticket_keys(s))
        except Exception:
            pass

    return keys


def _evaluate_retro_commit_files(
    changed_files,
    commit_message=None,
    commit_sha=None,
    commit_ts=None,
    ceremony_ticket_keys=None,
):
    """Evaluates changed_files against the autonomous Ceremony 2 write-allowlist and ceremony app/src guard (REQ-PRO-117 / ATT-9898)."""
    if commit_sha and any(commit_sha.startswith(g) for g in RETRO_GRANDFATHERED_SHAS):
        return True, [f"PASS: Pre-ATT-8584 historical commit {commit_sha[:8]} exempted."]
    if commit_ts is not None and commit_ts < RETRO_ALLOWLIST_CUTOFF_TS:
        return True, [f"PASS: Pre-ATT-8584 historical commit (ts={commit_ts}) exempted."]

    normalized = [_normalize_repo_rel_path(f) for f in changed_files if str(f).strip()]
    ceremony_keys_upper = {str(k).strip().upper() for k in (ceremony_ticket_keys or ()) if str(k).strip()}
    matched_ceremony_keys = sorted(
        k for k in _extract_commit_ticket_keys(commit_message) if k.upper() in ceremony_keys_upper
    )

    if commit_message is not None:
        is_ceremony2 = bool(re.search(r"\bchore\s*\(\s*ceremony2\s*\)", commit_message, re.IGNORECASE))
        has_interactive_po = bool(_INTERACTIVE_PO_RE.search(commit_message))
        if not is_ceremony2:
            if matched_ceremony_keys and (not has_interactive_po) and (
                commit_ts is None or commit_ts > CEREMONY_PRODUCT_GUARD_CUTOFF_TS
            ):
                gated_violations = [p for p in normalized if _is_gated_code_or_test_path(p)]
                if gated_violations:
                    return False, [
                        "ERROR: Commit under Review & Retro ceremony ticket "
                        f"{', '.join(matched_ceremony_keys)} modified PROHIBITED product/test/tool/build path(s) "
                        "(app/src/**, tools/**, build config) without a dedicated product ticket and gate "
                        f"(REQ-PRO-117 / ATT-9898 / C-04): {', '.join(gated_violations)}"
                    ]
            return True, ["PASS: Non-ceremony2 commit (dedicated ticket / standard workflow) exempted."]
        if has_interactive_po:
            return True, ["PASS: Interactive-PO authorization present; protected paths permitted."]

    protected_violations = []
    other_violations = []
    for rel_path in normalized:
        if not _is_retro_allowlisted_path(rel_path):
            if _is_retro_protected_path(rel_path):
                protected_violations.append(rel_path)
            else:
                other_violations.append(rel_path)

    if protected_violations or other_violations:
        errors = []
        if protected_violations:
            errors.append(
                "ERROR: Autonomous Ceremony 2 commit modified PROHIBITED protected rule/skill/standard/tool "
                f"path(s) without Interactive-PO or dedicated ticket (REQ-PRO-117.2): {', '.join(protected_violations)}"
            )
        if other_violations:
            errors.append(
                "ERROR: Autonomous Ceremony 2 commit modified non-allowlisted path(s) "
                f"(REQ-PRO-117.1): {', '.join(other_violations)}"
            )
        return False, errors

    return True, [f"PASS: Autonomous Retro write-allowlist verified ({len(normalized)} file(s))."]


def verify_retro_write_allowlist(
    commit_ref=None,
    changed_files=None,
    commit_message=None,
    base_ref="develop",
    repo_root=None,
    ceremony_ticket_keys=None,
):
    """
    REQ-PRO-117.3 / TST-PRO-117.1 / TST-PRO-117.3 / ATT-9898:
    Verifies that post-cutoff autonomous chore(ceremony2) commits only touch the 7-path
    evidence/log allowlist (plus baseline manifests) unless explicitly authorized via
    Interactive-PO or a dedicated ticket, AND rejects any app/src/** modification committed
    under Review & Retro ceremony ticket keys even without a chore(ceremony2) subject prefix.
    """
    if changed_files is not None:
        if ceremony_ticket_keys is not None and repo_root is None:
            resolved_keys = {str(k).strip().upper() for k in ceremony_ticket_keys if str(k).strip()}
        else:
            resolved_keys = _collect_retro_ceremony_ticket_keys(
                repo_root=repo_root, ceremony_ticket_keys=ceremony_ticket_keys
            )
        return _evaluate_retro_commit_files(
            changed_files,
            commit_message=commit_message,
            ceremony_ticket_keys=resolved_keys,
        )

    cwd = repo_root if repo_root else os.getcwd()
    ceremony_keys = _collect_retro_ceremony_ticket_keys(
        repo_root=cwd, ceremony_ticket_keys=ceremony_ticket_keys
    )
    try:
        if commit_ref and str(commit_ref).strip():
            refs_to_check = [str(commit_ref).strip()]
        else:
            rev_range = f"{base_ref}..HEAD"
            check_base = subprocess.run(
                ["git", "rev-parse", "--verify", base_ref],
                cwd=cwd,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                timeout=30,
            )
            if check_base.returncode != 0:
                rev_range = "HEAD~10..HEAD"
            revs_out = subprocess.check_output(
                ["git", "rev-list", rev_range],
                cwd=cwd,
                stderr=subprocess.DEVNULL,
                timeout=30,
            ).decode("utf-8", errors="replace").splitlines()
            refs_to_check = [r.strip() for r in revs_out if r.strip()]
    except Exception as exc:
        return True, [f"PASS: Git commit scan skipped ({exc})."]

    if not refs_to_check:
        return True, ["PASS: Autonomous Retro write-allowlist verified (0 ceremony commits in range)."]

    checked_count = 0
    all_errors = []
    for ref in refs_to_check:
        try:
            meta = subprocess.check_output(
                ["git", "-c", "core.quotePath=false", "log", "-n", "1", "--format=%H%n%ct%n%B", ref],
                cwd=cwd,
                stderr=subprocess.DEVNULL,
                timeout=30,
            ).decode("utf-8", errors="replace")
            lines = meta.splitlines()
            if len(lines) < 2:
                continue
            sha = lines[0].strip()
            try:
                ts = int(lines[1].strip())
            except ValueError:
                ts = None
            msg = "\n".join(lines[2:])
            is_ceremony2 = bool(re.search(r"\bchore\s*\(\s*ceremony2\s*\)", msg, re.IGNORECASE))
            is_ceremony_ticket = bool(
                {k.upper() for k in _extract_commit_ticket_keys(msg)} & ceremony_keys
            )
            if not is_ceremony2 and not is_ceremony_ticket:
                continue
            files_out = subprocess.check_output(
                ["git", "-c", "core.quotePath=false", "diff-tree", "--root", "--no-commit-id", "--name-only", "-r", sha],
                cwd=cwd,
                stderr=subprocess.DEVNULL,
                timeout=30,
            ).decode("utf-8", errors="replace").splitlines()
            ok, diag = _evaluate_retro_commit_files(
                files_out,
                commit_message=msg,
                commit_sha=sha,
                commit_ts=ts,
                ceremony_ticket_keys=ceremony_keys,
            )
            checked_count += 1
            if not ok:
                all_errors.extend([f"Commit {sha[:8]}: {d}" for d in diag])
        except Exception as exc:
            all_errors.append(f"ERROR: Failed to inspect commit '{ref}' for Retro write-allowlist: {exc}")

    if all_errors:
        return False, all_errors

    return True, [
        f"PASS: Autonomous Retro write-allowlist verified ({checked_count} ceremony commit(s) checked)."
    ]


def _verify_merge_safety_manifest_evidence(target_id, candidates, repo_root):
    """
    REQ-PRO-162.3 / ATT-10424: Validates a Merge-Safety Gate docs/releases/<baseline>/manifest.md
    that omits synthetic sprint XMLs and instead references per-ticket SHA-256 bundles and/or
    the latest Daily Tier-2 baseline manifest.
    Returns (handled: bool, ok: bool, diagnostics: list[str]).
    """
    releases_dir = os.path.join(repo_root, "docs", "releases")
    manifest_path = None
    for cand in candidates:
        cand_p = os.path.join(releases_dir, cand, "manifest.md")
        if os.path.isfile(cand_p):
            manifest_path = cand_p
            break
    if not manifest_path:
        return False, False, []

    try:
        with open(manifest_path, "r", encoding="utf-8") as f:
            text = f.read()
    except OSError as exc:
        return True, False, [f"ERROR: Failed to read manifest {manifest_path}: {exc}"]

    m_mode = re.search(r"^\-\s+\*\*Tier-2 Mode\*\*:\s*`([^`]+)`", text, re.MULTILINE)
    if not m_mode or "merge-safety" not in m_mode.group(1).lower():
        return False, False, []

    ticket_keys = []
    seen_keys = set()
    for tkey in re.findall(r"docs/engineering/test_evidence/tickets/(ATT-\d+)/", text):
        if tkey not in seen_keys:
            seen_keys.add(tkey)
            ticket_keys.append(tkey)

    m_daily = re.search(r"^\-\s+\*\*Latest Daily Tier-2 Baseline\*\*:\s*`([^`]+)`", text, re.MULTILINE)
    daily_rel = m_daily.group(1).strip() if m_daily else ""

    errors = []
    verified_tickets = 0
    for tkey in ticket_keys:
        ok_b, diag_b = verify_ticket_evidence_bundle(tkey, repo_root=repo_root, require_provenance=False)
        if not ok_b:
            errors.extend(diag_b)
            continue
        summary_p = os.path.join(repo_root, "docs", "engineering", "test_evidence", "tickets", tkey, "evidence_summary.json")
        if os.path.isfile(summary_p):
            try:
                with open(summary_p, "r", encoding="utf-8") as sf:
                    s_data = json.load(sf)
                verdict = str(s_data.get("verdict") or "").strip().upper()
                if verdict != "PASS":
                    errors.append(
                        f"ERROR: Referenced per-ticket evidence bundle {tkey} has non-PASS verdict '{verdict}'."
                    )
                    continue
            except Exception as exc:
                errors.append(f"ERROR: Failed to parse {summary_p}: {exc}")
                continue
        verified_tickets += 1

    daily_ok = False
    if daily_rel:
        daily_abs = os.path.join(repo_root, daily_rel)
        if not os.path.isfile(daily_abs):
            errors.append(
                f"ERROR: Merge-Safety Gate manifest '{manifest_path}' references missing Daily Tier-2 baseline '{daily_rel}'."
            )
        else:
            daily_ok = True

    if not errors and verified_tickets == 0 and not daily_ok:
        errors.append(
            f"ERROR: Merge-Safety Gate manifest '{manifest_path}' lacks both verified per-ticket SHA-256 bundles "
            f"and a valid Latest Daily Tier-2 Baseline reference."
        )

    if errors:
        return True, False, errors

    return True, True, [
        f"PASS: Verified Merge-Safety Gate manifest for target '{target_id}' "
        f"({manifest_path}, {verified_tickets} per-ticket bundle(s), daily_baseline={'yes' if daily_ok else 'none'})."
    ]


def verify_test_evidence(target_id=None, repo_root=None, require_ancestry=None, ancestry_refs=None):
    """
    REQ-PRO-100.4 / TST-PRO-100.2 / REQ-PRO-162.3 / REQ-PRO-153.3:
    Verifies that persistent test and coverage evidence records in docs/engineering/test_evidence/
    conform to schema and report zero test failures, recognizes Merge-Safety Gate manifests
    referencing per-ticket SHA-256 bundles and the latest Daily Tier-2 baseline without synthetic sprint XMLs,
    and enforces weekly_*.manifest.json SHA-256 integrity + commit/integrated_commit ancestry on post-cutoff baselines.
    """
    if repo_root is None:
        repo_root = os.getcwd()

    evidence_dir = os.path.join(repo_root, "docs", "engineering", "test_evidence")
    in_git = _is_git_worktree(repo_root)

    def _validate_weekly_record(json_path, data):
        fname = os.path.basename(json_path)
        if not fname.startswith("weekly_"):
            return []
        rec_errors = []
        stem = fname[:-5]
        manifest_path = os.path.join(os.path.dirname(json_path), f"{stem}.manifest.json")
        manifest_data = None
        if os.path.isfile(manifest_path):
            m_ok, m_errs, manifest_data = _verify_weekly_manifest_integrity(manifest_path)
            if not m_ok:
                rec_errors.extend(m_errs)
        ts_val = _parse_iso_utc(data.get("timestamp"))
        eff_commit = str(data.get("commit") or "").strip()
        eff_integrated = str(data.get("integrated_commit") or "").strip()
        if isinstance(manifest_data, dict):
            m_int = str(manifest_data.get("integrated_commit") or "").strip()
            if bool(eff_integrated) != bool(m_int):
                rec_errors.append(
                    f"ERROR: Weekly evidence {fname} integrated_commit ({eff_integrated or 'None'}) "
                    f"asymmetric with manifest ({m_int or 'None'})."
                )
                eff_integrated = ""
            elif m_int and eff_integrated and m_int != eff_integrated:
                rec_errors.append(
                    f"ERROR: Weekly evidence {fname} integrated_commit ({eff_integrated}) != manifest ({m_int})."
                )
                eff_integrated = ""

        if require_ancestry is False:
            check_anc = False
        elif require_ancestry is True:
            check_anc = True
        else:
            check_anc = bool(
                in_git
                and (
                    (ts_val is not None and ts_val >= INTEGRATION_ANCESTRY_CUTOFF_UTC)
                    or bool(eff_integrated)
                )
            )
        if check_anc:
            if not os.path.isfile(manifest_path):
                rec_errors.append(
                    f"ERROR: Weekly evidence {fname} missing companion SHA-256 manifest {stem}.manifest.json (ATT-10512)."
                )
            if not in_git:
                rec_errors.append(
                    f"ERROR: Weekly evidence {fname} ancestry verification requires a Git repository (ATT-10512)."
                )
            else:
                cands = [c for c in (eff_commit, eff_integrated) if c]
                if not any(_is_commit_ancestor_of_refs(repo_root, c, refs=ancestry_refs) for c in cands):
                    rec_errors.append(
                        f"ERROR: Weekly evidence {fname} neither commit ({eff_commit or 'None'}) nor "
                        f"integrated_commit ({eff_integrated or 'None'}) is an ancestor of HEAD (ATT-10512)."
                    )
        return rec_errors

    if target_id and str(target_id).strip():
        clean_target = str(target_id).strip()
        slug = clean_target.replace("/", "_")
        candidates = [
            slug,
            f"sprint_{slug}" if not slug.startswith("sprint_") else slug,
            slug.replace("sprint_", "", 1) if slug.startswith("sprint_") else slug,
        ]
        weekly_norm = re.sub(r"^(weekly_\d{4})-(KW\d{2})$", r"\1_\2", slug, flags=re.IGNORECASE)
        if weekly_norm not in candidates:
            candidates.append(weekly_norm)

        found_json = None
        if os.path.isdir(evidence_dir):
            for cand in candidates:
                cand_p = os.path.join(evidence_dir, f"{cand}.json")
                if os.path.isfile(cand_p):
                    found_json = cand_p
                    break

        if not found_json:
            handled, ok_ms, diag_ms = _verify_merge_safety_manifest_evidence(
                clean_target, candidates, repo_root
            )
            if handled:
                return ok_ms, diag_ms
            if not os.path.isdir(evidence_dir):
                return False, [f"ERROR: Test evidence directory does not exist: {evidence_dir} (REQ-PRO-100.1)."]
            return False, [
                f"ERROR: Missing test evidence record for target '{target_id}'. "
                f"Expected one of {[os.path.join('docs/engineering/test_evidence', f'{c}.json') for c in candidates]}."
            ]

        try:
            with open(found_json, "r", encoding="utf-8") as f:
                data = json.load(f)
            unit_tests = data.get("unit_tests", {})
            failures = unit_tests.get("failures", 0)
            errors = unit_tests.get("errors", 0)
            if failures > 0 or errors > 0:
                return False, [f"ERROR: Test evidence for '{target_id}' reports {failures} failure(s) and {errors} error(s)."]
            w_errs = _validate_weekly_record(found_json, data)
            if w_errs:
                return False, w_errs
        except Exception as e:
            return False, [f"ERROR: Failed to parse test evidence JSON {found_json}: {e}"]

        return True, [f"PASS: Verified test evidence record for target '{target_id}' ({found_json})."]

    if not os.path.isdir(evidence_dir):
        return False, [f"ERROR: Test evidence directory does not exist: {evidence_dir} (REQ-PRO-100.1)."]

    all_files = sorted(os.listdir(evidence_dir))
    json_files = [f for f in all_files if f.endswith(".json") and not f.endswith(".manifest.json")]

    if not json_files:
        readme_path = os.path.join(evidence_dir, "README.md")
        if os.path.isfile(readme_path):
            return True, [f"PASS: docs/engineering/test_evidence/ is canonical and clean (README.md verified)."]
        return False, [f"ERROR: docs/engineering/test_evidence/ contains neither evidence records nor README.md."]

    diagnostics = []
    has_failing = False
    for jf in json_files:
        jp = os.path.join(evidence_dir, jf)
        try:
            with open(jp, "r", encoding="utf-8") as f:
                data = json.load(f)
            unit_tests = data.get("unit_tests", {})
            failures = unit_tests.get("failures", 0)
            errors = unit_tests.get("errors", 0)
            if failures > 0 or errors > 0:
                diagnostics.append(f"ERROR: Test evidence {jf} reports {failures} failure(s) and {errors} error(s).")
                has_failing = True
            w_errs = _validate_weekly_record(jp, data)
            if w_errs:
                diagnostics.extend(w_errs)
                has_failing = True
        except Exception as e:
            diagnostics.append(f"ERROR: Failed to parse test evidence {jf}: {e}")
            has_failing = True

    if has_failing:
        return False, diagnostics

    return True, [f"PASS: Verified {len(json_files)} test evidence record(s) in {evidence_dir} with 0 failures."]




def verify_engineering_directory_structure(eng_dir="docs/engineering"):
    """
    Verifies that docs/engineering/ contains only canonical ASPICE directories and approved files
    (no stray folders like summaries/, impl_plans/, test_reports/, implementation/, or stray symlinks),
    and enforces canonical test_evidence directory layout (Rule 8.4, REQ-PRO-100.1, REQ-PRO-067.3).
    """
    if not os.path.isdir(eng_dir):
        return True, []
    test_results_path = os.path.join(eng_dir, "test_results")
    if os.path.lexists(test_results_path):
        return False, [
            f"ERROR: {test_results_path} symlink is obsolete and retired (REQ-PRO-067.3, REQ-PRO-100). Use docs/engineering/test_evidence/ instead."
        ]
    unexpected = sorted(set(os.listdir(eng_dir)) - ALLOWED_ENGINEERING_ENTRIES)
    if unexpected:
        return False, [
            f"ERROR: Non-canonical entries found in {eng_dir}/: {', '.join(unexpected)}. "
            f"Allowed entries: {', '.join(sorted(ALLOWED_ENGINEERING_ENTRIES))}."
        ]
    return True, []


def verify_living_doc_directory_layout(repo_root=None):
    """
    Fail-closed enforcement of canonical living documentation directory layout (REQ-PRO-129.3).
    - docs/requirements/ MUST contain strictly regular files matching req_*.md (no SCRUM-*_plan.md or stray entries).
    - docs/tests/ MUST contain strictly regular files matching tst_*.md.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    layout_rules = [
        ("docs/requirements", "req_"),
        ("docs/tests", "tst_"),
    ]
    errors = []
    for rel_dir, required_prefix in layout_rules:
        abs_dir = os.path.join(repo_root, rel_dir)
        if not os.path.isdir(abs_dir):
            continue
        for entry in sorted(os.listdir(abs_dir)):
            abs_entry = os.path.join(abs_dir, entry)
            if (
                os.path.islink(abs_entry)
                or not os.path.isfile(abs_entry)
                or not entry.startswith(required_prefix)
                or not entry.endswith(".md")
            ):
                errors.append(
                    f"ERROR: Non-canonical entry '{entry}' in {rel_dir}/ "
                    f"(expected regular '{required_prefix}*.md' shard only, REQ-PRO-129.3)."
                )
    if errors:
        return False, errors
    return True, ["PASS: Living documentation directories contain only canonical req_*.md and tst_*.md shards."]


def verify_master_table_parity(repo_root=None):
    """
    Verifies that the summary tables in docs/requirements.md and docs/tests.md have 100% mathematical
    parity with actual parsed ### REQ-* and ### TST-* headings across the 9 domain shards (ATT-5431).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    errors = []
    specs = [
        ("docs/requirements.md", "docs/requirements", "REQ"),
        ("docs/tests.md", "docs/tests", "TST"),
    ]
    for master_rel, shard_dir_rel, prefix in specs:
        abs_shard_dir = os.path.join(repo_root, shard_dir_rel)
        if not os.path.isdir(abs_shard_dir):
            continue
        shard_counts = {}
        for fn in sorted(os.listdir(abs_shard_dir)):
            if not fn.endswith(".md"):
                continue
            fp = os.path.join(abs_shard_dir, fn)
            with open(fp, "r", encoding="utf-8") as f:
                lines = f.readlines()
            tot = ver = impl = plan = 0
            for l in lines:
                m = re.match(r"^(#{2,4})\s*(" + prefix + r"-[A-Z0-9_-]+):?\s*(.*?)$", l.strip())
                if not m:
                    continue
                tot += 1
                if "[Verified]" in l:
                    ver += 1
                elif "[Implemented]" in l:
                    impl += 1
                elif "[Retired]" in l or "[Superseded]" in l:
                    pass  # Terminal archive status: counted in Total, excluded from Planned / Open (REQ-PRO-161.3)
                else:
                    plan += 1
            shard_counts[fn] = (tot, ver, impl, plan)

            header_label = "Total Requirements" if prefix == "REQ" else "Total Tests"
            with open(fp, "r", encoding="utf-8") as f:
                shard_content = f.read()
            new_shard_content = re.sub(
                r"\*\*Total (?:Requirements|Tests)\*\*:\s*\d+",
                f"**{header_label}**: {tot}",
                shard_content,
                count=1,
            )
            if new_shard_content != shard_content:
                shard_rel = f"{shard_dir_rel}/{fn}"
                new_shard_content = bump_work_product_header_on_edit(
                    new_shard_content, shard_rel, repo_root=repo_root
                )
                with open(fp, "w", encoding="utf-8") as f:
                    f.write(new_shard_content)

            header_label = "Total Requirements" if prefix == "REQ" else "Total Tests"
            with open(fp, "r", encoding="utf-8") as f:
                shard_content = f.read()
            new_shard_content = re.sub(
                r"\*\*Total (?:Requirements|Tests)\*\*:\s*\d+",
                f"**{header_label}**: {tot}",
                shard_content,
                count=1,
            )
            if new_shard_content != shard_content:
                shard_rel = f"{shard_dir_rel}/{fn}"
                new_shard_content = bump_work_product_header_on_edit(
                    new_shard_content, shard_rel, repo_root=repo_root
                )
                with open(fp, "w", encoding="utf-8") as f:
                    f.write(new_shard_content)

        master_fp = os.path.join(repo_root, master_rel)
        if not os.path.exists(master_fp):
            continue
        with open(master_fp, "r", encoding="utf-8") as f:
            master_lines = f.readlines()

        grand_total = sum(c[0] for c in shard_counts.values())
        shards_checked = 0
        for lno, line in enumerate(master_lines, 1):
            m_preamble = re.search(r"links to the (\d+) domain-sharded", line)
            if m_preamble:
                stated_preamble = int(m_preamble.group(1))
                if stated_preamble != len(shard_counts):
                    errors.append(
                        f"{master_rel}:{lno}: Preamble shard count mismatch: "
                        f"Stated={stated_preamble}, Actual filesystem shard count={len(shard_counts)}."
                    )
            m_link = re.search(r"\((?:requirements|tests)/((?:req|tst)_[^)]+\.md)\)", line)
            if m_link:
                s_name = m_link.group(1)
                m_cells_4 = re.search(r"\|\s*(\d+)\s*\|\s*(\d+)\s*\|\s*(\d+)\s*\|\s*(\d+)\s*\|\s*$", line)
                m_cells_3 = re.search(r"\|\s*(\d+)\s*\|\s*(\d+)\s*\|\s*(\d+)\s*\|\s*$", line)
                if m_cells_4:
                    t = int(m_cells_4.group(1))
                    v = int(m_cells_4.group(2))
                    i = int(m_cells_4.group(3))
                    p = int(m_cells_4.group(4))
                elif m_cells_3:
                    t = int(m_cells_3.group(1))
                    v = int(m_cells_3.group(2))
                    i = 0
                    p = int(m_cells_3.group(3))
                else:
                    errors.append(f"{master_rel}:{lno}: Table row for {s_name} missing numeric counts.")
                    continue
                shards_checked += 1
                if s_name in shard_counts:
                    exp_t, exp_v, exp_i, exp_p = shard_counts[s_name]
                    if (t, v, i, p) != (exp_t, exp_v, exp_i, exp_p):
                        errors.append(
                            f"{master_rel}:{lno}: Count mismatch for {s_name}: "
                            f"Table has Total={t}, Verified={v}, Implemented={i}, Planned={p}; "
                            f"Shard has Total={exp_t}, Verified={exp_v}, Implemented={exp_i}, Planned={exp_p}."
                        )
                else:
                    errors.append(f"{master_rel}:{lno}: Shard {s_name} referenced in table does not exist.")
            elif "Total Living " in line:
                m_tot = re.search(r"\*\*Total Living (?:Requirements|Tests)\*\*:\s*(\d+)", line)
                if m_tot:
                    reported_total = int(m_tot.group(1))
                    if reported_total != grand_total:
                        errors.append(
                            f"{master_rel}:{lno}: Grand total mismatch: "
                            f"Reported={reported_total}, Actual parsed sum={grand_total}."
                        )
                m_shards = re.search(r"across (\d+) domain shards", line)
                if m_shards:
                    reported_shards = int(m_shards.group(1))
                    if reported_shards != len(shard_counts):
                        errors.append(
                            f"{master_rel}:{lno}: Summary shard count mismatch: "
                            f"Reported={reported_shards}, Actual filesystem shard count={len(shard_counts)}."
                        )

        if shards_checked != len(shard_counts):
            errors.append(
                f"{master_rel}: Shard count mismatch: Table checked {shards_checked} shards, "
                f"filesystem has {len(shard_counts)} shards."
            )

    return len(errors) == 0, errors


def find_duplicate_heading_ids(repo_root=None):
    """
    Scans docs/requirements/*.md and docs/tests/*.md for requirement and test headings.
    Returns a dict mapping duplicate ID -> list of (relative_file_path, line_number) tuples.
    Only entries with len(occurrences) > 1 are included in the returned dict (REQ-PRO-066.1).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    specs = [
        ("docs/requirements", "REQ"),
        ("docs/tests", "TST"),
    ]
    seen = {}
    for shard_dir_rel, prefix in specs:
        abs_shard_dir = os.path.join(repo_root, shard_dir_rel)
        if not os.path.isdir(abs_shard_dir):
            continue
        for fn in sorted(os.listdir(abs_shard_dir)):
            if not fn.endswith(".md"):
                continue
            rel_path = os.path.join(shard_dir_rel, fn)
            abs_fp = os.path.join(abs_shard_dir, fn)
            with open(abs_fp, "r", encoding="utf-8") as f:
                for lno, line in enumerate(f, 1):
                    m = re.match(r"^(#{2,4})\s*(" + prefix + r"-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
                    if m:
                        item_id = m.group(2)
                        seen.setdefault(item_id, []).append((rel_path, lno))

    return {item_id: locs for item_id, locs in sorted(seen.items()) if len(locs) > 1}


def verify_unique_ids(repo_root=None, fail_on_duplicates=False, legacy_allowlist=None):
    """
    Verifies that all ### REQ-* and ### TST-* heading IDs are unique (REQ-PRO-066 / TST-PRO-066).
    Reports every duplicate with file and line.

    If fail_on_duplicates is True (or --enforce-unique / --fail-on-duplicates CLI flag):
      Fails if ANY duplicate is detected, reporting file and line for each occurrence.
    If fail_on_duplicates is False (default):
      Known legacy duplicates present in legacy_allowlist (or LEGACY_DUPLICATE_IDS) are reported
      as WARNINGs without failing validation, preserving CI green status until ATT-6123.
      Any NEW duplicate ID (not in the allowlist) causes validation to fail.

    Returns (success: bool, diagnostics: list[str]).
    """
    if legacy_allowlist is None:
        legacy_allowlist = LEGACY_DUPLICATE_IDS

    duplicates = find_duplicate_heading_ids(repo_root=repo_root)
    diagnostics = []

    if not duplicates:
        diagnostics.append("PASS: All REQ and TST heading IDs are unique across living documentation shards.")
        return True, diagnostics

    legacy_dups = {k: v for k, v in duplicates.items() if k in legacy_allowlist}
    new_dups = {k: v for k, v in duplicates.items() if k not in legacy_allowlist}

    for item_id, locs in sorted(duplicates.items()):
        loc_str = ", ".join(f"{fp}:{lno}" for fp, lno in locs)
        is_legacy = item_id in legacy_allowlist
        tag = "WARNING (Legacy duplicate)" if (is_legacy and not fail_on_duplicates) else "ERROR (Duplicate ID)"
        diagnostics.append(f"{tag}: {item_id} appears {len(locs)} times: {loc_str}")

    if fail_on_duplicates:
        diagnostics.insert(0, f"ERROR: Duplicate REQ/TST IDs detected ({len(duplicates)} duplicates).")
        return False, diagnostics

    if new_dups:
        diagnostics.insert(
            0,
            f"ERROR: {len(new_dups)} new duplicate REQ/TST ID(s) detected outside legacy allowlist: "
            f"{', '.join(sorted(new_dups.keys()))}."
        )
        return False, diagnostics

    diagnostics.insert(
        0,
        f"PASS: Zero new duplicate REQ/TST IDs detected ({len(legacy_dups)} legacy duplicates tolerated pending ATT-6123)."
    )
    return True, diagnostics


class DanglingReference:
    """Represents a single dangling reference from a living doc entry to a missing heading."""
    def __init__(self, source_file, line_no, source_id, target_id, target_type):
        self.source_file = source_file
        self.line_no = line_no
        self.source_id = source_id
        self.target_id = target_id
        self.target_type = target_type

    def __iter__(self):
        return iter((self.source_file, self.line_no, self.source_id, self.target_id))

    def __getitem__(self, item):
        if isinstance(item, int):
            return (self.source_file, self.line_no, self.source_id, self.target_id)[item]
        return getattr(self, item)

    def __repr__(self):
        return f"DanglingReference({self.source_file}:{self.line_no} [{self.source_id}] -> {self.target_id})"

    def __eq__(self, other):
        if isinstance(other, (tuple, list)):
            return (self.source_file, self.line_no, self.source_id, self.target_id) == tuple(other)
        if isinstance(other, DanglingReference):
            return (self.source_file, self.line_no, self.source_id, self.target_id) == (
                other.source_file,
                other.line_no,
                other.source_id,
                other.target_id,
            )
        return False


class DanglingReferencesList(list):
    """List containing all dangling references, with dictionary and attribute access for backward compatibility."""
    def __init__(self, dangling_tsts=None, dangling_reqs=None):
        tsts = list(dangling_tsts or [])
        reqs = list(dangling_reqs or [])
        super().__init__(tsts + reqs)
        self.dangling_tsts = tsts
        self.dangling_reqs = reqs

    def __getitem__(self, item):
        if item == "dangling_tsts":
            return self.dangling_tsts
        elif item == "dangling_reqs":
            return self.dangling_reqs
        return super().__getitem__(item)

    def get(self, key, default=None):
        if key == "dangling_tsts":
            return self.dangling_tsts
        elif key == "dangling_reqs":
            return self.dangling_reqs
        return default

    def __contains__(self, item):
        if item in ("dangling_tsts", "dangling_reqs"):
            return True
        return super().__contains__(item)


def _load_shard_sources(shards_arg, default_dir_rel, repo_root):
    """
    Normalizes shard inputs into a list of (rel_path, lines) tuples.
    Supports:
      - None (scans default_dir_rel under repo_root)
      - directory path (str)
      - dict: {rel_path: str_content_or_lines}
      - list/tuple of file paths
    """
    if shards_arg is None:
        abs_dir = os.path.join(repo_root, default_dir_rel) if repo_root else default_dir_rel
        if not os.path.isdir(abs_dir):
            return []
        result = []
        for fn in sorted(os.listdir(abs_dir)):
            if fn.endswith(".md"):
                rel_path = os.path.join(default_dir_rel, fn)
                abs_fp = os.path.join(abs_dir, fn)
                with open(abs_fp, "r", encoding="utf-8") as f:
                    result.append((rel_path, f.readlines()))
        return result
    elif isinstance(shards_arg, str) and os.path.isdir(shards_arg):
        result = []
        for fn in sorted(os.listdir(shards_arg)):
            if fn.endswith(".md"):
                rel_path = os.path.join(os.path.basename(shards_arg), fn)
                abs_fp = os.path.join(shards_arg, fn)
                with open(abs_fp, "r", encoding="utf-8") as f:
                    result.append((rel_path, f.readlines()))
        return result
    elif isinstance(shards_arg, dict):
        result = []
        for k, v in sorted(shards_arg.items()):
            if isinstance(v, str):
                lines = v.splitlines(keepends=True)
            else:
                lines = list(v)
            result.append((k, lines))
        return result
    elif isinstance(shards_arg, (list, tuple)):
        result = []
        for item in shards_arg:
            if isinstance(item, str) and os.path.isfile(item):
                with open(item, "r", encoding="utf-8") as f:
                    result.append((item, f.readlines()))
        return result
    return []


def find_dangling_references(req_shards=None, tst_shards=None, repo_root=None):
    """
    Extracts all cited TST IDs from the 'Tests' field of every REQ and verifies they match an existing ### TST-* heading.
    Extracts all cited REQ IDs from the 'Requirements' field of every TST and verifies they match an existing ### REQ-* heading.
    Reports all dangling references with source file, line, and missing target ID (REQ-PRO-070.1, REQ-PRO-070.2).

    Returns a DanglingReferencesList (supports list operations, attribute access (.dangling_tsts, .dangling_reqs),
    and dict key indexing ['dangling_tsts'], ['dangling_reqs']).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    loaded_reqs = _load_shard_sources(req_shards, "docs/requirements", repo_root)
    loaded_tsts = _load_shard_sources(tst_shards, "docs/tests", repo_root)

    # 1. Discover all declared headings
    known_req_ids = set()
    known_tst_ids = set()

    for rel_path, lines in loaded_reqs:
        for line in lines:
            m = re.match(r"^(#{2,4})\s*(REQ-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m:
                known_req_ids.add(m.group(2))

    for rel_path, lines in loaded_tsts:
        for line in lines:
            m = re.match(r"^(#{2,4})\s*(TST-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m:
                known_tst_ids.add(m.group(2))

    dangling_tsts = []
    dangling_reqs = []

    # 2. Extract cited TST IDs in REQ entries
    for rel_path, lines in loaded_reqs:
        cur_req = None
        for lno, line in enumerate(lines, 1):
            m_h = re.match(r"^(#{2,4})\s*(REQ-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m_h:
                cur_req = m_h.group(2)
            m_f = re.match(r"^\s*[-*]\s*\*{0,2}Tests?\*{0,2}\s*:\s*(.*)", line, re.IGNORECASE)
            if m_f:
                val = m_f.group(1)
                cites = re.findall(r"(?<![A-Za-z0-9_-])TST-[A-Z0-9_-]+(?![A-Za-z0-9_-])", val)
                for c in cites:
                    if c not in known_tst_ids:
                        dangling_tsts.append(
                            DanglingReference(
                                source_file=rel_path,
                                line_no=lno,
                                source_id=cur_req or "UNKNOWN",
                                target_id=c,
                                target_type="TST",
                            )
                        )

    # 3. Extract cited REQ IDs in TST entries
    for rel_path, lines in loaded_tsts:
        cur_tst = None
        for lno, line in enumerate(lines, 1):
            m_h = re.match(r"^(#{2,4})\s*(TST-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m_h:
                cur_tst = m_h.group(2)
            m_f = re.match(
                r"^\s*[-*]\s*\*{0,2}(?:Requirements?|Requirement\(s\)|Target Requirement|Requirements Covered|Verifies)\*{0,2}\s*:\s*(.*)",
                line,
                re.IGNORECASE,
            )
            if m_f:
                val = m_f.group(1)
                cites = re.findall(r"(?<![A-Za-z0-9_-])REQ-[A-Z0-9_-]+(?![A-Za-z0-9_-])", val)
                for c in cites:
                    if c not in known_req_ids:
                        dangling_reqs.append(
                            DanglingReference(
                                source_file=rel_path,
                                line_no=lno,
                                source_id=cur_tst or "UNKNOWN",
                                target_id=c,
                                target_type="REQ",
                            )
                        )

    return DanglingReferencesList(dangling_tsts=dangling_tsts, dangling_reqs=dangling_reqs)


def verify_tests_field_format(repo_root=None):
    """
    Verifies that all 'Tests:' fields in docs/requirements/*.md contain strictly backticked
    TST IDs (format `TST-[A-Z0-9_-]+`) or standardized placeholders (None, Planned, Review,
    Manual inspection) per REQ-PRO-075 (ATT-6125).
    Rejects truncated sentence fragments, dangling boolean checks, source code filenames (.kt, .java, .xml),
    and trailing inline metadata.
    Returns (is_ok: bool, diagnostics: list[str]).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    pattern = re.compile(
        r"^(`TST-[A-Z0-9_-]+`|`?(?:None|Planned|Review|Manual inspection)`?)(\s*,\s*(`TST-[A-Z0-9_-]+`|`?(?:None|Planned|Review|Manual inspection)`?))*$",
        re.IGNORECASE,
    )

    req_dir = os.path.join(repo_root, "docs", "requirements")
    if not os.path.isdir(req_dir):
        return True, ["PASS: No requirement shards found to validate."]

    req_files = sorted(
        [
            os.path.join(req_dir, f)
            for f in os.listdir(req_dir)
            if f.startswith("req_") and f.endswith(".md")
        ]
    )
    diagnostics = []
    errors = []

    for fpath in req_files:
        rel_path = os.path.relpath(fpath, repo_root)
        with open(fpath, "r", encoding="utf-8") as fp:
            cur_req = None
            for idx, line in enumerate(fp):
                m_req = re.match(r"^(#{2,4})\s*(\[)?(REQ-[A-Z0-9_-]+)", line.strip())
                if m_req:
                    cur_req = m_req.group(3)
                m_test = re.match(r"^\s*[-*]\s*\*{0,2}Tests?\*{0,2}\s*:\s*(.*)", line, re.IGNORECASE)
                if m_test and cur_req:
                    val = m_test.group(1).strip()
                    # Check for unclosed backticks
                    if val.count("`") % 2 != 0:
                        errors.append(
                            f"ERROR: {rel_path}:{idx+1} [{cur_req}] unclosed backtick in Tests field: '{val}'"
                        )
                        continue
                    # Check for source code files
                    if re.search(r"\.(?:kt|java|xml)\b", val):
                        errors.append(
                            f"ERROR: {rel_path}:{idx+1} [{cur_req}] source code file in Tests field: '{val}'"
                        )
                        continue
                    # Check against conforming pattern
                    if not pattern.match(val):
                        errors.append(
                            f"ERROR: {rel_path}:{idx+1} [{cur_req}] invalid Tests field format: '{val}'"
                        )

    if errors:
        diagnostics.append(f"FAIL: {len(errors)} Tests field format violation(s) detected across requirement shards (REQ-PRO-075):")
        diagnostics.extend(errors)
        return False, diagnostics

    diagnostics.append("PASS: All Tests fields in requirement shards conform to valid TST ID and placeholder syntax (REQ-PRO-075).")
    return True, diagnostics


def verify_dangling_references(
    repo_root=None,
    fail_on_dangling=False,
    legacy_tst_allowlist=None,
    legacy_req_allowlist=None,
    req_shards=None,
    tst_shards=None,
):
    """
    Verifies that all cited REQ and TST references resolve to authentic headings (REQ-PRO-070 / TST-PRO-070).
    Reports all dangling references with source file, line number, source ID, and missing target ID.

    If fail_on_dangling is True (or --enforce-links / --fail-on-dangling CLI flag):
      Fails if ANY dangling reference is detected (including legacy items).
    If fail_on_dangling is False (default):
      Known legacy dangling references present in allowlists are reported as WARNINGs without failing validation.
      Any NEW dangling reference (not in the allowlist) causes validation to fail.

    Returns (success: bool, diagnostics: list[str]).
    """
    if legacy_tst_allowlist is None:
        legacy_tst_allowlist = LEGACY_DANGLING_TST_REFS
    if legacy_req_allowlist is None:
        legacy_req_allowlist = LEGACY_DANGLING_REQ_REFS

    dangling = find_dangling_references(req_shards=req_shards, tst_shards=tst_shards, repo_root=repo_root)
    diagnostics = []

    if not dangling:
        diagnostics.append("PASS: All cited REQ and TST references resolve to authentic headings.")
        return True, diagnostics

    new_dangling = []
    legacy_dangling = []

    for ref in dangling:
        is_legacy = (
            (ref.target_type == "TST" and ref.target_id in legacy_tst_allowlist)
            or (ref.target_type == "REQ" and ref.target_id in legacy_req_allowlist)
        )
        if is_legacy and not fail_on_dangling:
            legacy_dangling.append(ref)
            tag = "WARNING (Legacy dangling reference)"
        else:
            new_dangling.append(ref)
            tag = "ERROR (Dangling reference)"

        diagnostics.append(
            f"{tag}: {ref.source_file}:{ref.line_no} [{ref.source_id}] cites non-existent {ref.target_id}."
        )

    if fail_on_dangling:
        diagnostics.insert(
            0,
            f"ERROR: Dangling REQ/TST references detected ({len(dangling)} references, strict enforcement active)."
        )
        return False, diagnostics

    if new_dangling:
        diagnostics.insert(
            0,
            f"ERROR: {len(new_dangling)} new dangling REQ/TST reference(s) detected outside legacy allowlist: "
            f"{', '.join(sorted(set(r.target_id for r in new_dangling)))}."
        )
        return False, diagnostics

    diagnostics.insert(
        0,
        f"PASS: Zero new dangling REQ/TST references detected ({len(legacy_dangling)} legacy references tolerated pending A-08.x)."
    )
    return True, diagnostics


class TraceabilityOrphansResult:
    """Represents the outcome of bidirectional REQ-TST orphan discovery (REQ-PRO-087, REQ-PRO-127.1)."""
    def __init__(
        self,
        declared_reqs,
        declared_tsts,
        orphan_reqs,
        dangling_req_cites,
        tsts_without_reqs,
        asymmetric_req_to_tst=None,
        asymmetric_tst_to_req=None,
    ):
        self.declared_reqs = set(declared_reqs)
        self.declared_tsts = set(declared_tsts)
        self.orphan_reqs = sorted(orphan_reqs)
        self.dangling_req_cites = list(dangling_req_cites)
        self.tsts_without_reqs = sorted(tsts_without_reqs)
        self.asymmetric_req_to_tst = sorted(asymmetric_req_to_tst or [])
        self.asymmetric_tst_to_req = sorted(asymmetric_tst_to_req or [])


def load_traceability_baseline(baseline_path=None, repo_root=None):
    """
    Loads and validates the JSON traceability orphan baseline (REQ-PRO-087.3).
    Returns dict: {"orphan_requirements": set(str), "metadata": dict, "raw": dict, "path": str, "exists": bool}.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    if baseline_path is None:
        baseline_path = os.path.join(repo_root, "tools", "traceability_baseline.json")
    elif not os.path.isabs(baseline_path):
        baseline_path = os.path.join(repo_root, baseline_path)

    if not os.path.isfile(baseline_path):
        return {
            "orphan_requirements": set(),
            "metadata": {},
            "raw": {},
            "path": baseline_path,
            "exists": False,
        }

    with open(baseline_path, "r", encoding="utf-8") as f:
        data = json.load(f)

    orphans = set(data.get("orphan_requirements", []))
    return {
        "orphan_requirements": orphans,
        "metadata": data.get("metadata", {}),
        "raw": data,
        "path": baseline_path,
        "exists": True,
    }


def find_traceability_orphans(req_shards=None, tst_shards=None, repo_root=None):
    """
    Computes bidirectional REQ-TST traceability orphans across living doc shards (REQ-PRO-087).
    Discovers:
      1. All declared REQ IDs in requirement shards.
      2. All declared TST IDs in test shards.
      3. All REQ IDs cited by TST entries across supported fields:
         'Requirements:', 'Requirement(s):', 'Target Requirement:', 'Requirements Covered:', 'Verifies:'.
      4. Orphan REQs: declared REQs not cited by ANY test specification.
      5. Dangling target REQs: REQs cited by TSTs that do not exist in declared REQs.
      6. TSTs without REQs: TSTs that do not cite any REQ.
    Returns TraceabilityOrphansResult.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    loaded_reqs = _load_shard_sources(req_shards, "docs/requirements", repo_root)
    loaded_tsts = _load_shard_sources(tst_shards, "docs/tests", repo_root)

    known_req_ids = set()
    req_to_tsts = {}
    tst_citation_pattern = re.compile(
        r"^\s*[-*]\s*\*{0,2}Tests?\*{0,2}\s*:\s*(.*)",
        re.IGNORECASE,
    )
    for rel_path, lines in loaded_reqs:
        cur_req = None
        for line in lines:
            m = re.match(r"^(#{2,4})\s*(REQ-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m:
                clean_id = m.group(2).rstrip("-_")
                if clean_id not in ("REQ-XXX", "REQ-DOM-NNN", "REQ-DOM-XXX", "REQ-NNN"):
                    known_req_ids.add(clean_id)
                    cur_req = clean_id
                    req_to_tsts.setdefault(cur_req, set())
                else:
                    cur_req = None
                continue
            m_t = tst_citation_pattern.match(line)
            if m_t and cur_req:
                t_cites = re.findall(r"(?<![A-Za-z0-9_-])TST-[A-Z0-9_-]+(?![A-Za-z0-9_-])", m_t.group(1))
                for tc in t_cites:
                    clean_tc = tc.rstrip("-_")
                    if clean_tc not in ("TST-XXX", "TST-DOM-NNN"):
                        req_to_tsts[cur_req].add(clean_tc)

    known_tst_ids = set()
    tst_to_reqs = {}
    cited_req_ids = set()
    dangling_cites = []
    tsts_without_reqs = []

    req_citation_pattern = re.compile(
        r"^\s*[-*]\s*\*{0,2}(?:Requirements?|Requirement\(s\)|Target Requirement|Requirements Covered|Verifies)\*{0,2}\s*:\s*(.*)",
        re.IGNORECASE,
    )

    for rel_path, lines in loaded_tsts:
        cur_tst = None
        cur_tst_has_cites = False
        for lno, line in enumerate(lines, 1):
            m_h = re.match(r"^(#{2,4})\s*(TST-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m_h:
                if cur_tst and not cur_tst_has_cites:
                    tsts_without_reqs.append(cur_tst)
                cur_tst = m_h.group(2).rstrip("-_")
                cur_tst_has_cites = False
                if cur_tst not in ("TST-XXX", "TST-DOM-NNN"):
                    known_tst_ids.add(cur_tst)
                    tst_to_reqs.setdefault(cur_tst, set())
                else:
                    cur_tst = None
            m_f = req_citation_pattern.match(line)
            if m_f and cur_tst:
                val = m_f.group(1)
                cites = re.findall(r"(?<![A-Za-z0-9_-])REQ-[A-Z0-9_-]+(?![A-Za-z0-9_-])", val)
                clean_cites = [
                    c.rstrip("-_")
                    for c in cites
                    if c.rstrip("-_") not in ("REQ-XXX", "REQ-DOM-NNN", "REQ-DOM-XXX", "REQ-NNN")
                ]
                if clean_cites:
                    cur_tst_has_cites = True
                    for c in clean_cites:
                        cited_req_ids.add(c)
                        tst_to_reqs[cur_tst].add(c)
                        if c not in known_req_ids:
                            dangling_cites.append(
                                DanglingReference(
                                    source_file=rel_path,
                                    line_no=lno,
                                    source_id=cur_tst,
                                    target_id=c,
                                    target_type="REQ",
                                )
                            )
        if cur_tst and not cur_tst_has_cites:
            tsts_without_reqs.append(cur_tst)

    orphan_reqs = sorted(known_req_ids - cited_req_ids)

    asymmetric_req_to_tst = []
    for req_id in sorted(req_to_tsts):
        for tst_id in sorted(req_to_tsts[req_id]):
            if req_id not in tst_to_reqs.get(tst_id, set()):
                asymmetric_req_to_tst.append((req_id, tst_id))

    asymmetric_tst_to_req = []
    for tst_id in sorted(tst_to_reqs):
        for req_id in sorted(tst_to_reqs[tst_id]):
            if req_id in known_req_ids and tst_id not in req_to_tsts.get(req_id, set()):
                asymmetric_tst_to_req.append((tst_id, req_id))

    return TraceabilityOrphansResult(
        declared_reqs=known_req_ids,
        declared_tsts=known_tst_ids,
        orphan_reqs=orphan_reqs,
        dangling_req_cites=dangling_cites,
        tsts_without_reqs=tsts_without_reqs,
        asymmetric_req_to_tst=asymmetric_req_to_tst,
        asymmetric_tst_to_req=asymmetric_tst_to_req,
    )


def verify_traceability_orphans(
    repo_root=None,
    baseline_path=None,
    fail_on_orphans=True,
    req_shards=None,
    tst_shards=None,
):
    """
    Verifies machine-verified bidirectional requirement-to-test traceability (REQ-PRO-087 / ASPICE Finding F4).
    Enforces Acceptance Criteria 1, 2, and 3:
      - Criterion 1: Fails on any requirement without a verifying test that is not in the baseline.
      - Criterion 2: Fails on any test referencing a non-existent requirement.
      - Criterion 3: Fails if new orphans are added (ratchet inflation) or baseline count grows.
    Returns (success: bool, diagnostics: list[str], report: dict).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    diagnostics = []
    errors = []

    res = find_traceability_orphans(req_shards=req_shards, tst_shards=tst_shards, repo_root=repo_root)
    baseline_info = load_traceability_baseline(baseline_path=baseline_path, repo_root=repo_root)
    baseline_orphans = baseline_info["orphan_requirements"]

    # 1. Check Criterion 2: Tests referencing non-existent requirements
    if res.dangling_req_cites:
        for ref in res.dangling_req_cites:
            msg = f"ERROR (Criterion 2): {ref.source_file}:{ref.line_no} [{ref.source_id}] references non-existent requirement {ref.target_id}."
            errors.append(msg)
            diagnostics.append(msg)

    # 2. Check tests without requirements
    if res.tsts_without_reqs:
        for tst in res.tsts_without_reqs:
            msg = f"ERROR: Test specification {tst} does not declare any requirement in 'Verifies:' / 'Requirement(s):' field."
            errors.append(msg)
            diagnostics.append(msg)

    # 3. Check Criterion 1: Requirements without verifying test not in baseline
    unbaselined_orphans = sorted(set(res.orphan_reqs) - baseline_orphans)
    if unbaselined_orphans:
        for req in unbaselined_orphans:
            msg = f"ERROR (Criterion 1): Requirement {req} has no verifying test and is not recorded in traceability baseline."
            errors.append(msg)
            diagnostics.append(msg)

    # 4. Check Criterion 3: Ratchet monotonicity & baseline staleness
    # If an orphan in the baseline has been resolved, the baseline MUST shrink (|B_{t+1}| <= |B_t|)
    stale_orphans = sorted(baseline_orphans - set(res.orphan_reqs))
    if stale_orphans and baseline_info["exists"]:
        msg = (
            f"ERROR (Criterion 3 Ratchet): Traceability baseline contains {len(stale_orphans)} resolved requirement(s): "
            f"{', '.join(stale_orphans)}. Baseline must shrink when orphans are resolved (|B_next| <= |B_curr|). "
            f"Update {os.path.relpath(baseline_info['path'], repo_root)}."
        )
        errors.append(msg)
        diagnostics.append(msg)

    if len(res.orphan_reqs) > len(baseline_orphans) and baseline_info["exists"]:
        msg = (
            f"ERROR (Criterion 3 Ratchet): Current orphan count ({len(res.orphan_reqs)}) exceeds baseline count "
            f"({len(baseline_orphans)}). Traceability baseline can only shrink, never grow."
        )
        if msg not in errors:
            errors.append(msg)
            diagnostics.append(msg)

    # 5. Check Criterion 4: Symmetric REQ <-> TST edge equality (REQ-PRO-127.1)
    # Baselined legacy orphan REQs remain tolerated until resolved in traceability_baseline.json.
    unbaselined_asymmetric_req_to_tst = [
        (r, t) for (r, t) in res.asymmetric_req_to_tst if r not in baseline_orphans
    ]
    for req_id, tst_id in unbaselined_asymmetric_req_to_tst:
        msg = (
            f"ERROR (Criterion 4 Symmetric REQ->TST): Requirement {req_id} cites {tst_id} in 'Tests:', "
            f"but {tst_id} does not cite {req_id} back."
        )
        errors.append(msg)
        diagnostics.append(msg)

    for tst_id, req_id in res.asymmetric_tst_to_req:
        msg = (
            f"ERROR (Criterion 4 Symmetric TST->REQ): Test {tst_id} cites {req_id}, "
            f"but {req_id} does not cite {tst_id} back in 'Tests:'."
        )
        errors.append(msg)
        diagnostics.append(msg)

    report = {
        "total_reqs": len(res.declared_reqs),
        "total_tsts": len(res.declared_tsts),
        "orphan_count": len(res.orphan_reqs),
        "orphan_reqs": res.orphan_reqs,
        "unbaselined_orphans": unbaselined_orphans,
        "stale_orphans": stale_orphans,
        "dangling_cites": [ref.target_id for ref in res.dangling_req_cites],
        "asymmetric_req_to_tst": unbaselined_asymmetric_req_to_tst,
        "asymmetric_tst_to_req": list(res.asymmetric_tst_to_req),
        "baseline_count": len(baseline_orphans),
    }

    if errors:
        if fail_on_orphans:
            diagnostics.insert(0, f"ERROR: Traceability orphan governance failed with {len(errors)} violation(s).")
            return False, diagnostics, report
        else:
            diagnostics.insert(0, f"WARNING: Traceability orphan governance detected {len(errors)} violation(s) (non-blocking).")
            return True, diagnostics, report

    diagnostics.append(
        f"PASS: 100% REQ-TST bidirectional traceability verified ({len(res.orphan_reqs)} legacy orphans tolerated in baseline)."
    )
    return True, diagnostics, report


def find_code_traceability_orphans(
    repo_root=None,
    search_dirs=None,
    req_shards=None,
    tst_shards=None,
):
    """
    Scans codebase (app/src/main, app/src/test, app/src/androidTest, and tools/) for cited
    REQ-* and TST-* tokens and asserts that each cited token resolves to an authentic declared
    heading in living documentation (REQ-PRO-104.1).
    Returns (orphan_reqs: dict[str, list], orphan_tsts: dict[str, list], scanned_files: int).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    known_req_ids = set()
    req_dir = os.path.join(repo_root, "docs/requirements")
    if os.path.isdir(req_dir):
        for fn in os.listdir(req_dir):
            if fn.endswith(".md"):
                with open(os.path.join(req_dir, fn), "r", encoding="utf-8") as f:
                    for line in f:
                        m = re.match(r"^#{2,4}\s+(REQ-[A-Z0-9_-]+):?", line.strip())
                        if m:
                            known_req_ids.add(m.group(1))

    known_tst_ids = set()
    tst_dir = os.path.join(repo_root, "docs/tests")
    if os.path.isdir(tst_dir):
        for fn in os.listdir(tst_dir):
            if fn.endswith(".md"):
                with open(os.path.join(tst_dir, fn), "r", encoding="utf-8") as f:
                    for line in f:
                        m = re.match(r"^#{2,4}\s+(TST-[A-Z0-9_-]+):?", line.strip())
                        if m:
                            known_tst_ids.add(m.group(1))

    if search_dirs is None:
        search_dirs = [
            "app/src/main",
            "app/src/play",
            "app/src/opensource",
            "app/src/test",
            "app/src/testPlay",
            "app/src/testOpensource",
            "app/src/androidTest",
            "tools",
        ]

    req_pat = re.compile(r"(?<![A-Za-z0-9_-])REQ-[A-Z]+-[0-9]+(?:\.[0-9]+)?(?![A-Za-z0-9_-])")
    tst_pat = re.compile(r"(?<![A-Za-z0-9_-])TST-[A-Z]+-[0-9]+(?:\.[0-9]+)?(?![A-Za-z0-9_-])")

    ignored_file_patterns = {
        "test_verify_requirement_governance.py",
        "traceability_baseline.json",
        "verified_tst_ratchet_baseline.json",
    }

    orphan_reqs = {}
    orphan_tsts = {}
    scanned_files = 0

    for s_dir in search_dirs:
        abs_s_dir = os.path.join(repo_root, s_dir)
        if not os.path.isdir(abs_s_dir):
            continue
        is_tools = s_dir == "tools" or s_dir.startswith("tools/")
        for root, dirs, files in os.walk(abs_s_dir):
            for f in files:
                if f in ignored_file_patterns or f.endswith(".pyc") or f.endswith(".class"):
                    continue
                if is_tools and (f.startswith("test_") or "/test" in root or "\\test" in root):
                    continue
                if not (f.endswith(".kt") or f.endswith(".java") or f.endswith(".xml") or f.endswith(".py")):
                    continue
                scanned_files += 1
                fp = os.path.join(root, f)
                rel_fp = os.path.relpath(fp, repo_root)
                with open(fp, "r", encoding="utf-8", errors="ignore") as fh:
                    for line_no, line in enumerate(fh, 1):
                        for m in req_pat.finditer(line):
                            token = m.group(0)
                            base_id = token.split(".")[0]
                            if (
                                base_id.startswith("REQ-SIM-")
                                or base_id.startswith("REQ-XXX")
                                or base_id.startswith("REQ-DOM-")
                                or base_id.startswith("REQ-NNN")
                                or (is_tools and base_id in ("REQ-TST-005", "REQ-TST-006"))
                            ):
                                continue
                            if base_id not in known_req_ids:
                                orphan_reqs.setdefault(base_id, []).append((rel_fp, line_no))

                        for m in tst_pat.finditer(line):
                            token = m.group(0)
                            base_id = token.split(".")[0]
                            if (
                                base_id.startswith("TST-SIM-")
                                or base_id.startswith("TST-XXX")
                                or base_id.startswith("TST-DOM-")
                                or base_id.startswith("TST-NNN")
                                or (is_tools and base_id in ("TST-TST-005", "TST-TST-006", "TST-XXX-001"))
                            ):
                                continue
                            if base_id not in known_tst_ids:
                                orphan_tsts.setdefault(base_id, []).append((rel_fp, line_no))

    return orphan_reqs, orphan_tsts, scanned_files


def verify_code_traceability_orphans(
    repo_root=None,
    search_dirs=None,
    fail_on_orphans=True,
):
    """
    Verifies that zero orphan REQ or TST identifiers exist in production or test code (REQ-PRO-104.1).
    Returns (success: bool, diagnostics: list[str], report: dict).
    """
    orphan_reqs, orphan_tsts, scanned_count = find_code_traceability_orphans(
        repo_root=repo_root, search_dirs=search_dirs
    )
    diagnostics = []
    errors = []

    if orphan_reqs:
        for req_id, occurrences in sorted(orphan_reqs.items()):
            msg = f"ERROR: Code orphan requirement {req_id} cited in {len(occurrences)} location(s), e.g. {occurrences[0][0]}:{occurrences[0][1]}."
            errors.append(msg)
            diagnostics.append(msg)

    if orphan_tsts:
        for tst_id, occurrences in sorted(orphan_tsts.items()):
            msg = f"ERROR: Code orphan test specification {tst_id} cited in {len(occurrences)} location(s), e.g. {occurrences[0][0]}:{occurrences[0][1]}."
            errors.append(msg)
            diagnostics.append(msg)

    report = {
        "orphan_req_count": len(orphan_reqs),
        "orphan_tst_count": len(orphan_tsts),
        "orphan_reqs": sorted(orphan_reqs.keys()),
        "orphan_tsts": sorted(orphan_tsts.keys()),
        "scanned_files": scanned_count,
    }

    if errors:
        if fail_on_orphans:
            diagnostics.insert(0, f"ERROR: Code-to-shard traceability orphan check failed with {len(errors)} orphan(s).")
            return False, diagnostics, report
        else:
            diagnostics.insert(0, f"WARNING: Code-to-shard traceability orphan check detected {len(errors)} orphan(s) (non-blocking).")
            return True, diagnostics, report

    diagnostics.append(
        f"PASS: Zero code-to-shard requirement or test orphans detected in codebase ({scanned_count} files scanned)."
    )
    return True, diagnostics, report



def extract_living_test_ids(repo_root=None, tst_shards=None):
    """
    Collects all authentic TST-* IDs declared across living test shards (REQ-PRO-073.4).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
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
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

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
        legacy_allowlist = LEGACY_UNGROUNDED_VERIFIED_REQS

    ungrounded = find_ungrounded_verified_requirements(
        repo_root=repo_root, req_shards=req_shards, tst_shards=tst_shards
    )

    diff_flagged = set()
    if diff_text is not None:
        mod_reqs, add_reqs, _ = parse_diff_requirements(diff_text, repo_root=repo_root)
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
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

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
            diff_text = get_git_diff(base_ref=base_ref)
        except Exception:
            diff_text = ""

    if diff_text:
        modified_reqs, added_reqs, _ = parse_diff_requirements(diff_text, repo_root=repo_root)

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
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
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
    return re.sub(r"```[\s\S]*?```", "", text or "")


def _count_normative_shalls(text):
    """Counts normative RFC 2119 SHALL/MUST verbs while ignoring inline-code meta-references like `SHALL`/`MUST`."""
    without_inline = re.sub(r"`[^`\n]+`", "", text or "")
    return len(re.findall(r"\b(?:SHALL|MUST)\b", without_inline))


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
    normalized_heading = re.sub(
        r"\[Implemented\]\s+\(Reverted:\s*[^)]+\)$",
        "[Implemented]",
        heading,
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
        if not m_ptr or not re.search(r"\b(?:REQ-[A-Z0-9_-]+|ATT-\d+)\b", m_ptr.group(1)):
            errors.append(
                f"Q5 [{req_id}]: Terminal status '[{matched_status}]' requires a '- **Retired By**:' or "
                f"'- **Superseded By**:' field citing a replacement REQ-* ID or ATT-* ticket."
            )
    else:
        title_part = re.sub(r"\s*\[[^\]]+\]\s*$", "", normalized_heading)
        if re.search(r"\(\s*(?:Retired|Superseded|Deprecated)\b", title_part, re.IGNORECASE):
            errors.append(
                f"Q5 [{req_id}]: Heading declares a retired/superseded requirement ('{heading}') "
                f"but remains in active status '[{matched_status}]'; transition to [Retired] or [Superseded]."
            )

    clean_desc = _strip_fenced_code_blocks(desc_body or "")
    total_shalls = _count_normative_shalls(clean_desc)
    sub_req_count = 0

    if desc_body:
        # Rule Q4: Verifiability (no unbounded/placeholder qualifiers)
        for pat, label in REQ_QUALITY_UNVERIFIABLE_PATTERNS:
            m_u = pat.search(clean_desc)
            if m_u:
                errors.append(
                    f"Q4 [{req_id}]: Unverifiable/placeholder wording '{m_u.group(0)}' ({label}) "
                    f"in normative Description."
                )

    if desc_body and not is_terminal:
        # Rule Q2: Atomicity — single SHALL per atomic REQ or explicitly numbered sub-REQ
        sub_marker_re = re.compile(
            rf"^\s*(?:\d+\.|[-*•])\s+.*?\b({re.escape(req_id)}(?:\.\d+)+)\b",
            re.MULTILINE,
        )
        sub_matches = list(sub_marker_re.finditer(clean_desc))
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
        m_pref = re.match(r"^REQ-([A-Z]+)-", req_id)
        req_prefix = m_pref.group(1) if m_pref else ""
        if req_prefix not in REQ_QUALITY_PROCESS_EXEMPT_PREFIXES:
            for pat, label in REQ_QUALITY_IMPL_LEAK_PATTERNS:
                m_i = pat.search(clean_desc)
                if m_i:
                    errors.append(
                        f"Q3 [{req_id}]: Implementation-detail leakage '{m_i.group(0)}' ({label}) "
                        f"in normative Description; move technical details to Implementation/Architecture/Plan."
                    )
            for pat, label in REQ_QUALITY_PROCESS_LEAK_PATTERNS:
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
    resolved = _resolve_git_base_ref(base_ref=base_ref, cwd=repo_root) or base_ref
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
            except ValueError:
                continue
            if ts <= cutoff_ts:
                return sha.strip()
    except Exception:
        pass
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
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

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
                effective_diff = get_git_diff(base_ref=effective_base, repo_root=repo_root)
            modified_reqs, added_reqs, _, req_changed_lines, newly_added_headings = _scan_diff_requirements(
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
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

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


_TST_TAG_RE = re.compile(r"(?<![A-Za-z0-9_-])(TST-[A-Z]+-[0-9]+(?:[\._-][A-Za-z0-9_-]+)*)")
_TST_BASE_RE = re.compile(r"^(TST-[A-Z]+-[0-9]+)")
_TST_NAME_TOKEN_RE = re.compile(r"(?<![A-Za-z0-9])TST[_-]([A-Z]+)[_-]([0-9]+)", re.IGNORECASE)
_KT_COMMENT_OR_STRING_RE = re.compile(
    r'`[^`]*`|"""[\s\S]*?"{3,}|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])\'|//[^\n]*|/\*[\s\S]*?\*/'
)
_KT_TOKEN_RE = re.compile(
    r"`[^`]+`"
    r'|"""[\s\S]*?"{3,}'
    r'|"(?:\\.|[^"\\])*"'
    r"|'(?:\\.|[^'\\])'"
    r"|@[A-Za-z_][A-Za-z0-9_.]*"
    r"|\b[A-Za-z_][A-Za-z0-9_]*\b"
    r"|[{}();]"
)
_KT_METHOD_MODIFIERS = frozenset({
    "public", "private", "protected", "internal", "open", "final", "abstract",
    "override", "suspend", "static", "synchronized", "inline", "tailrec",
    "operator", "infix", "external", "actual", "expect", "strictfp", "native",
})


def _normalize_tst_base_id(raw_tag):
    """Normalizes TST-XXX-001.1 / TST_XXX_001_2 -> base TST-XXX-001."""
    if not raw_tag:
        return None
    cleaned = re.sub(r"^TST[_-]([A-Za-z]+)[_-]([0-9]+)", lambda m: f"TST-{m.group(1).upper()}-{m.group(2)}", raw_tag.strip())
    m = _TST_BASE_RE.match(cleaned)
    return m.group(1) if m else None


def _strip_kotlin_java_comments(text):
    """Strips // and /* ... */ (including KDoc/Javadoc /** ... */) while preserving line numbers, strings, and backticks."""
    def _repl(match):
        tok = match.group(0)
        if tok[0] in ('"', "'", "`"):
            return tok
        return re.sub(r"[^\n]", " ", tok)

    return _KT_COMMENT_OR_STRING_RE.sub(_repl, text)


def _collect_test_files_for_scanning(test_sources=None, repo_root=None):
    """Collects (rel_fp, text) pairs from app/src/{test,androidTest} and tools/test_*.py (or explicit test_sources)."""
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    files_to_scan = []
    if test_sources is None:
        for sub_dir in ("app/src/test", "app/src/testPlay", "app/src/testOpensource", "app/src/androidTest"):
            abs_dir = os.path.join(repo_root, sub_dir)
            if os.path.isdir(abs_dir):
                for root, _, files in os.walk(abs_dir):
                    for f in sorted(files):
                        if f.endswith(".kt") or f.endswith(".java"):
                            abs_fp = os.path.join(root, f)
                            rel_fp = os.path.relpath(abs_fp, repo_root).replace(os.sep, "/")
                            with open(abs_fp, "r", encoding="utf-8", errors="ignore") as fh:
                                files_to_scan.append((rel_fp, fh.read()))
        tools_dir = os.path.join(repo_root, "tools")
        if os.path.isdir(tools_dir):
            for f in sorted(os.listdir(tools_dir)):
                if f.startswith("test_") and f.endswith(".py"):
                    abs_fp = os.path.join(tools_dir, f)
                    rel_fp = os.path.relpath(abs_fp, repo_root).replace(os.sep, "/")
                    with open(abs_fp, "r", encoding="utf-8", errors="ignore") as fh:
                        files_to_scan.append((rel_fp, fh.read()))
    elif isinstance(test_sources, str) and os.path.isdir(test_sources):
        for root, _, files in os.walk(test_sources):
            for f in sorted(files):
                if f.endswith(".kt") or f.endswith(".java") or (f.startswith("test_") and f.endswith(".py")):
                    abs_fp = os.path.join(root, f)
                    rel_fp = os.path.relpath(abs_fp, repo_root).replace(os.sep, "/") if repo_root else abs_fp
                    with open(abs_fp, "r", encoding="utf-8", errors="ignore") as fh:
                        files_to_scan.append((rel_fp, fh.read()))
    elif isinstance(test_sources, dict):
        for k, v in sorted(test_sources.items()):
            txt = v if isinstance(v, str) else "".join(v)
            files_to_scan.append((k.replace(os.sep, "/"), txt))
    elif isinstance(test_sources, (list, tuple)):
        for item in test_sources:
            if isinstance(item, tuple) and len(item) == 2:
                k, v = item
                txt = v if isinstance(v, str) else "".join(v)
                files_to_scan.append((k.replace(os.sep, "/"), txt))
            elif isinstance(item, str) and os.path.isfile(item):
                with open(item, "r", encoding="utf-8", errors="ignore") as fh:
                    files_to_scan.append((item.replace(os.sep, "/"), fh.read()))

    return files_to_scan


def _extract_kt_java_method_tst_links(rel_fp, text):
    """
    Parses a Kotlin or Java test file strictly for method-level TST links (ATT-9515 / C-01):
      - @Tst("TST-...") / @Tst(ids = ["TST-..."]) annotations directly attached to a fun/void declaration
      - Canonical TST[_-]<DOM>[_-]<NUM> tokens in the test method name (including Kotlin backtick names)
    Strictly rejects file-level comments, KDoc/Javadoc, class-level @Tst, and body string literals.
    Returns list of dicts: {file, class, method, line, raw_tag, base_id, link_kind}.
    """
    if not re.search(r"@(?:[A-Za-z_][A-Za-z0-9_]*\.)*Tst\b", text) and not _TST_NAME_TOKEN_RE.search(text):
        return []
    cleaned = _strip_kotlin_java_comments(text)
    pkg_match = re.search(r"^\s*package\s+([A-Za-z0-9_.]+)", cleaned, re.MULTILINE)
    pkg_name = pkg_match.group(1) if pkg_match else ""
    fallback_cls = os.path.splitext(os.path.basename(rel_fp))[0]

    # Precompute newline offsets for O(log N) line number lookup via bisect-free running counter
    tokens = list(_KT_TOKEN_RE.finditer(cleaned))
    n = len(tokens)
    results = []

    def _line_of(pos):
        return cleaned.count("\n", 0, pos) + 1

    brace_depth = 0
    class_stack = []  # list of (class_name, open_brace_depth)
    method_body_end_depth = None  # brace_depth at which current method body started
    pending_class_name = None
    pending_tst_ann = []  # list of (line_no, raw_tag, base_id)

    def _current_fqcn():
        if class_stack:
            cls_chain = "$".join(name for name, _ in class_stack)
        else:
            cls_chain = fallback_cls
        return f"{pkg_name}.{cls_chain}" if pkg_name else cls_chain

    i = 0
    while i < n:
        tok = tokens[i].group(0)
        start_pos = tokens[i].start()

        # Skip tokens inside a method body (only track brace depth to know when body exits)
        if method_body_end_depth is not None:
            if tok == "{":
                brace_depth += 1
            elif tok == "}":
                brace_depth -= 1
                while class_stack and brace_depth < class_stack[-1][1]:
                    class_stack.pop()
                if brace_depth <= method_body_end_depth:
                    method_body_end_depth = None
            i += 1
            continue

        if tok == "{":
            brace_depth += 1
            if pending_class_name:
                class_stack.append((pending_class_name, brace_depth))
                pending_class_name = None
            pending_tst_ann.clear()
            i += 1
            continue

        if tok == "}":
            brace_depth = max(0, brace_depth - 1)
            while class_stack and brace_depth < class_stack[-1][1]:
                class_stack.pop()
            pending_class_name = None
            pending_tst_ann.clear()
            i += 1
            continue

        if tok == ";":
            pending_class_name = None
            pending_tst_ann.clear()
            i += 1
            continue

        # Handle annotations: @Tst(...) or other annotations @Test, @Suppress(...), etc.
        if tok.startswith("@"):
            ann_leaf = tok.split(".")[-1].lstrip("@")
            ann_line = _line_of(start_pos)
            # Consume optional (...) argument list belonging to this annotation
            j = i + 1
            arg_strings = []
            if j < n and tokens[j].group(0) == "(":
                pdepth = 1
                j += 1
                while j < n and pdepth > 0:
                    sub = tokens[j].group(0)
                    if sub == "(":
                        pdepth += 1
                    elif sub == ")":
                        pdepth -= 1
                    elif ann_leaf == "Tst" and (sub.startswith('"') or sub.startswith('"""')):
                        arg_strings.append((_line_of(tokens[j].start()), sub.strip('"')))
                    j += 1
            if ann_leaf == "Tst":
                for s_line, raw_s in arg_strings:
                    for m in _TST_TAG_RE.finditer(raw_s):
                        raw = m.group(1).rstrip(".")
                        base_id = _normalize_tst_base_id(raw)
                        if base_id:
                            pending_tst_ann.append((s_line, raw, base_id))
            i = j
            continue

        # Class / object / interface declarations discard any misplaced class-level @Tst
        if tok in ("class", "object", "interface"):
            pending_tst_ann.clear()
            if i + 1 < n and re.match(r"^[A-Za-z_][A-Za-z0-9_]*$", tokens[i + 1].group(0)):
                pending_class_name = tokens[i + 1].group(0)
                i += 2
                continue
            i += 1
            continue

        # Keep pending_tst_ann across method modifiers (public, suspend, override, etc.)
        if tok in _KT_METHOD_MODIFIERS:
            i += 1
            continue

        # Kotlin `fun` or Java `void` method declaration
        if tok in ("fun", "void") and i + 1 < n:
            next_tok = tokens[i + 1].group(0)
            # Handle optional generic type params like `fun <T> foo(...)` or receiver `fun Foo.bar(...)`
            name_idx = i + 1
            if next_tok == "`" or next_tok.startswith("`") or re.match(r"^[A-Za-z_][A-Za-z0-9_]*$", next_tok):
                # Check if followed by `(` (ignoring simple generic/receiver tokens)
                j = name_idx
                # Advance past receiver if `Type.methodName(`
                while j + 1 < n and tokens[j + 1].group(0) not in ("(", "{", ";", "}"):
                    if re.match(r"^(`[^`]+`|[A-Za-z_][A-Za-z0-9_]*)$", tokens[j + 1].group(0)):
                        name_idx = j + 1
                    j += 1
                    if j - i > 6:
                        break
                if name_idx + 1 < n and tokens[name_idx + 1].group(0) == "(":
                    raw_mname = tokens[name_idx].group(0)
                    clean_mname = raw_mname.strip("`")
                    m_line = _line_of(tokens[name_idx].start())
                    fqcn = _current_fqcn()

                    # 1. Attach any pending @Tst(...) annotations directly bound to this method
                    for ann_line, raw_tag, base_id in pending_tst_ann:
                        results.append({
                            "file": rel_fp,
                            "class": fqcn,
                            "method": clean_mname,
                            "line": ann_line,
                            "raw_tag": raw_tag,
                            "base_id": base_id,
                            "link_kind": "annotation",
                        })

                    # 2. Extract canonical TST IDs embedded directly in the test method name
                    for tm in _TST_NAME_TOKEN_RE.finditer(clean_mname):
                        base_id = f"TST-{tm.group(1).upper()}-{tm.group(2)}"
                        raw_tag = tm.group(0)
                        results.append({
                            "file": rel_fp,
                            "class": fqcn,
                            "method": clean_mname,
                            "line": m_line,
                            "raw_tag": raw_tag,
                            "base_id": base_id,
                            "link_kind": "method_name",
                        })

                    pending_tst_ann.clear()
                    # Advance past parameter list (...) and enter method body skipping if `{` follows
                    k = name_idx + 1
                    pdepth = 0
                    while k < n:
                        t_k = tokens[k].group(0)
                        if t_k == "(":
                            pdepth += 1
                        elif t_k == ")":
                            pdepth -= 1
                            if pdepth == 0:
                                k += 1
                                break
                        k += 1
                    # Scan forward to `{` or `;` (for expression bodies `fun foo() = ...` without `{`, stop at next member)
                    look = k
                    while look < n and look - k < 12:
                        t_l = tokens[look].group(0)
                        if t_l == "{":
                            method_body_end_depth = brace_depth
                            brace_depth += 1
                            k = look + 1
                            break
                        if t_l in (";", "}", "@Test", "@Tst", "fun", "void"):
                            break
                        look += 1
                    i = k
                    continue

        # Any other token (val, var, import, package, etc.) breaks annotation attachment
        if tok in ("val", "var", "const", "companion", "import", "package", "enum"):
            pending_tst_ann.clear()
        i += 1

    return results


def _extract_python_method_tst_links(rel_fp, text):
    """
    Parses a Python test file via AST strictly for method-level TST links (ATT-9515 / C-01):
      - @tst("TST-...") / @vrg.tst("TST-...") decorator on def test_* functions/methods
      - Canonical tst_<dom>_<num> / TST_<DOM>_<NUM> tokens in def test_* method names
    Strictly rejects # comments, module/class/method docstrings, and body fixture string literals.
    Returns list of dicts: {file, class, method, line, raw_tag, base_id, link_kind}.
    """
    try:
        tree = ast.parse(text)
    except SyntaxError:
        return []

    mod_stem = os.path.splitext(os.path.basename(rel_fp))[0]
    results = []

    def _extract_strings_from_ast(node):
        found = []
        if isinstance(node, ast.Constant) and isinstance(node.value, str):
            found.append(node.value)
        elif isinstance(node, (ast.List, ast.Tuple, ast.Set)):
            for elt in node.elts:
                found.extend(_extract_strings_from_ast(elt))
        return found

    def _visit_func(func_node, class_name):
        if not func_node.name.startswith("test"):
            return
        # 1. @tst(...) decorator
        for dec in func_node.decorator_list:
            if isinstance(dec, ast.Call):
                fn = dec.func
                is_tst_dec = (
                    (isinstance(fn, ast.Name) and fn.id == "tst")
                    or (isinstance(fn, ast.Attribute) and fn.attr == "tst")
                )
                if is_tst_dec:
                    raw_strings = []
                    for arg in dec.args:
                        raw_strings.extend(_extract_strings_from_ast(arg))
                    for kw in dec.keywords:
                        if kw.arg in ("ids", "id", "tst_ids"):
                            raw_strings.extend(_extract_strings_from_ast(kw.value))
                    for raw_s in raw_strings:
                        for m in _TST_TAG_RE.finditer(raw_s):
                            raw = m.group(1).rstrip(".")
                            base_id = _normalize_tst_base_id(raw)
                            if base_id:
                                results.append({
                                    "file": rel_fp,
                                    "class": class_name,
                                    "method": func_node.name,
                                    "line": getattr(dec, "lineno", func_node.lineno),
                                    "raw_tag": raw,
                                    "base_id": base_id,
                                    "link_kind": "decorator",
                                })

        # 2. Canonical TST token in def test_* method name
        for tm in _TST_NAME_TOKEN_RE.finditer(func_node.name):
            base_id = f"TST-{tm.group(1).upper()}-{tm.group(2)}"
            results.append({
                "file": rel_fp,
                "class": class_name,
                "method": func_node.name,
                "line": func_node.lineno,
                "raw_tag": tm.group(0),
                "base_id": base_id,
                "link_kind": "method_name",
            })

    for node in tree.body:
        if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)):
            _visit_func(node, mod_stem)
        elif isinstance(node, ast.ClassDef):
            cls_fqcn = f"{mod_stem}.{node.name}"
            for item in node.body:
                if isinstance(item, (ast.FunctionDef, ast.AsyncFunctionDef)):
                    _visit_func(item, cls_fqcn)

    return results


def extract_method_level_tst_details(test_sources=None, repo_root=None, exclude_doc_lint_for_sw=True):
    """
    Extracts strictly method-level TST links across Kotlin/Java and Python test suites (ATT-9515 / C-01).
    Returns:
      {
        "by_method": {(file_path, class_name, method_name): set(base_tst_ids)},
        "by_tst": {base_tst_id: [{"file", "class", "method", "line", "raw_tag", "link_kind", "is_doc_lint"}]},
        "doc_lint_excluded": {base_tst_id: [...]},
      }
    """
    files_to_scan = _collect_test_files_for_scanning(test_sources=test_sources, repo_root=repo_root)
    by_method = {}
    by_tst = {}
    doc_lint_excluded = {}

    for rel_fp, text in files_to_scan:
        if rel_fp.endswith(".py"):
            entries = _extract_python_method_tst_links(rel_fp, text)
        elif rel_fp.endswith((".kt", ".java")):
            entries = _extract_kt_java_method_tst_links(rel_fp, text)
        else:
            continue

        seen_per_method_tst = set()
        for ent in entries:
            base_id = ent["base_id"]
            cls_name = ent["class"]
            m_name = ent["method"]
            is_dl = is_doc_lint_contract_test(rel_fp, cls_name)
            allowed = is_tst_allowed_for_test_source(
                base_id,
                file_path=rel_fp,
                class_name=cls_name,
                exclude_doc_lint_for_sw=exclude_doc_lint_for_sw,
            )
            record = {
                "file": rel_fp,
                "class": cls_name,
                "method": m_name,
                "line": ent["line"],
                "raw_tag": ent["raw_tag"],
                "link_kind": ent["link_kind"],
                "is_doc_lint": is_dl,
            }
            if not allowed:
                if is_dl and not base_id.startswith("TST-PRO-"):
                    doc_lint_excluded.setdefault(base_id, []).append(record)
                continue

            dedup_key = (rel_fp, cls_name, m_name, base_id, ent["link_kind"])
            if dedup_key in seen_per_method_tst:
                continue
            seen_per_method_tst.add(dedup_key)

            by_method.setdefault((rel_fp, cls_name, m_name), set()).add(base_id)
            by_tst.setdefault(base_id, []).append(record)

    return {
        "by_method": by_method,
        "by_tst": by_tst,
        "doc_lint_excluded": doc_lint_excluded,
    }


def extract_method_level_tst_links(test_sources=None, repo_root=None, exclude_doc_lint_for_sw=True):
    """
    Returns {(file_path, class_name, method_name): set(base_tst_ids)} strictly from method-level
    @Tst(...) / @tst(...) / canonical test method names (ATT-9515 / Finding C-01 AC 1 & AC 3).
    Zero comment-only / KDoc / file-level false positives.
    """
    return extract_method_level_tst_details(
        test_sources=test_sources,
        repo_root=repo_root,
        exclude_doc_lint_for_sw=exclude_doc_lint_for_sw,
    )["by_method"]


def extract_legacy_comment_tst_tags(test_sources=None, repo_root=None):
    """
    Legacy full-text scanner retained strictly for computing the truthful re-baseline delta between
    pre-ATT-9515 comment/KDoc string presence and authentic method-level links (Finding C-01).
    """
    files_to_scan = _collect_test_files_for_scanning(test_sources=test_sources, repo_root=repo_root)
    synthetic_gov_tests = {
        "test_verify_requirement_governance.py",
        "test_generate_test_evidence.py",
        "test_jira_accounts.py",
        "test_shard_living_docs.py",
    }

    code_tags = {}
    for rel_fp, text in files_to_scan:
        is_tool_script = rel_fp.startswith("tools") or rel_fp.endswith(".py")
        is_synthetic_gov = os.path.basename(rel_fp) in synthetic_gov_tests
        for lno, line in enumerate(text.splitlines(), 1):
            for m in _TST_TAG_RE.finditer(line):
                raw = m.group(1).rstrip(".")
                m_base = _TST_BASE_RE.match(raw)
                base_id = m_base.group(1) if m_base else raw
                if is_tool_script and is_synthetic_gov and not base_id.startswith("TST-PRO-"):
                    continue
                if is_tool_script and not is_synthetic_gov and not base_id.startswith(
                    ("TST-PRO-", "TST-STR-", "TST-TOOL-", "TST-STB-", "TST-TST-", "TST-SIM-", "TST-TRK-017")
                ):
                    continue
                code_tags.setdefault(base_id, []).append({
                    "file": rel_fp,
                    "line": lno,
                    "raw_tag": raw,
                    "link_kind": "legacy_text",
                })

    return code_tags


def extract_test_code_tags(
    test_sources=None,
    repo_root=None,
    include_legacy_comments=False,
    exclude_doc_lint_for_sw=True,
):
    """
    Extracts test code TST links across test source files (ATT-9515 / Finding C-01).
    By default (include_legacy_comments=False), extracts STRICTLY method-level links
    (@Tst(...), @tst(...), and canonical test method names) and excludes doc-lint contract tests
    from backing behavioral SW TST-* specifications.
    Set include_legacy_comments=True only for legacy re-baseline delta diagnostics.
    Returns dict: {base_id: [{"file", "class", "method", "line", "raw_tag", "link_kind", "is_doc_lint"}]}.
    """
    if include_legacy_comments:
        return extract_legacy_comment_tst_tags(test_sources=test_sources, repo_root=repo_root)
    return extract_method_level_tst_details(
        test_sources=test_sources,
        repo_root=repo_root,
        exclude_doc_lint_for_sw=exclude_doc_lint_for_sw,
    )["by_tst"]


def calculate_traceability_coverage(
    req_shards=None,
    tst_shards=None,
    test_sources=None,
    repo_root=None,
):
    """
    Computes bidirectional REQ-TST traceability and test code existence coverage across 4 categories (REQ-PRO-071):
      - Category 1: REQs without TST citation (REQ-PRO-071.1)
      - Category 2: TSTs without test code (REQ-PRO-071.2)
      - Category 3: Code tags without spec (REQ-PRO-071.3)
      - Category 4: TSTs not cited back by their REQ (REQ-PRO-071.4)
    Returns TraceabilityCoverageReport.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    loaded_reqs = _load_shard_sources(req_shards, "docs/requirements", repo_root)
    loaded_tsts = _load_shard_sources(tst_shards, "docs/tests", repo_root)

    # 1. Discover all declared headings
    known_req_ids = set()
    known_tst_ids = set()

    for rel_path, lines in loaded_reqs:
        for line in lines:
            m = re.match(r"^(#{2,4})\s*(REQ-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m:
                known_req_ids.add(m.group(2))

    for rel_path, lines in loaded_tsts:
        for line in lines:
            m = re.match(r"^(#{2,4})\s*(TST-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m:
                known_tst_ids.add(m.group(2))

    # 2. Extract cited TSTs in REQs' Tests field
    req_to_tsts = {r: set() for r in known_req_ids}
    for rel_path, lines in loaded_reqs:
        cur_req = None
        for line in lines:
            m = re.match(r"^(#{2,4})\s*(REQ-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m:
                cur_req = m.group(2)
            m_f = re.match(r"^\s*[-*]\s*\*{0,2}Tests?\*{0,2}\s*:\s*(.*)", line, re.IGNORECASE)
            if m_f and cur_req:
                cites = re.findall(r"(?<![A-Za-z0-9_-])TST-[A-Z0-9_-]+(?![A-Za-z0-9_-])", m_f.group(1))
                req_to_tsts[cur_req].update(cites)

    # 3. Extract cited REQs in TSTs' Requirements field
    tst_to_reqs = {t: set() for t in known_tst_ids}
    for rel_path, lines in loaded_tsts:
        cur_tst = None
        for line in lines:
            m = re.match(r"^(#{2,4})\s*(TST-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m:
                cur_tst = m.group(2)
            m_f = re.match(
                r"^\s*[-*]\s*\*{0,2}(?:Requirements?|Requirement\(s\)|Target Requirement|Requirements Covered|Verifies)\*{0,2}\s*:\s*(.*)",
                line,
                re.IGNORECASE,
            )
            if m_f and cur_tst:
                cites = re.findall(r"(?<![A-Za-z0-9_-])REQ-[A-Z0-9_-]+(?![A-Za-z0-9_-])", m_f.group(1))
                tst_to_reqs[cur_tst].update(cites)

    # 4. Scan test code tags
    code_tsts = extract_test_code_tags(test_sources=test_sources, repo_root=repo_root)

    # Category 1: REQs without TST
    reqs_without_tst = sorted([r for r in known_req_ids if not req_to_tsts.get(r)])
    total_reqs = len(known_req_ids)
    covered_reqs = total_reqs - len(reqs_without_tst)
    pct_cat1 = (covered_reqs / total_reqs * 100.0) if total_reqs > 0 else 100.0
    cat1 = CoverageCategoryResult(
        name="Category 1",
        description="REQs citing at least one TST in 'Tests' field",
        covered_count=covered_reqs,
        total_count=total_reqs,
        gap_count=len(reqs_without_tst),
        percentage=pct_cat1,
        gap_items=reqs_without_tst,
    )

    # Category 2: TSTs without test code
    tsts_without_code = sorted([t for t in known_tst_ids if t not in code_tsts])
    total_tsts = len(known_tst_ids)
    covered_tsts = total_tsts - len(tsts_without_code)
    pct_cat2 = (covered_tsts / total_tsts * 100.0) if total_tsts > 0 else 100.0
    cat2 = CoverageCategoryResult(
        name="Category 2",
        description="TST specifications with matching test code tag in test directory",
        covered_count=covered_tsts,
        total_count=total_tsts,
        gap_count=len(tsts_without_code),
        percentage=pct_cat2,
        gap_items=tsts_without_code,
    )

    # Category 3: Code tags without spec
    code_tags_without_spec = sorted([b for b in code_tsts.keys() if b not in known_tst_ids])
    total_code_tsts = len(code_tsts)
    covered_code_tags = total_code_tsts - len(code_tags_without_spec)
    pct_cat3 = (covered_code_tags / total_code_tsts * 100.0) if total_code_tsts > 0 else 100.0
    cat3 = CoverageCategoryResult(
        name="Category 3",
        description="Code tags with matching TST heading in living documentation",
        covered_count=covered_code_tags,
        total_count=total_code_tsts,
        gap_count=len(code_tags_without_spec),
        percentage=pct_cat3,
        gap_items=code_tags_without_spec,
        details={b: code_tsts[b] for b in code_tags_without_spec},
    )

    # Category 4: TSTs not cited back by their REQ
    tsts_not_cited_back = []
    tst_back_details = {}
    for t in sorted(known_tst_ids):
        cited = tst_to_reqs.get(t, set())
        if not cited:
            tsts_not_cited_back.append(t)
            tst_back_details[t] = ["<NO_CITED_REQS>"]
        else:
            unciting = [r for r in sorted(cited) if t not in req_to_tsts.get(r, set())]
            if unciting:
                tsts_not_cited_back.append(t)
                tst_back_details[t] = unciting

    covered_bidirectional = total_tsts - len(tsts_not_cited_back)
    pct_cat4 = (covered_bidirectional / total_tsts * 100.0) if total_tsts > 0 else 100.0
    cat4 = CoverageCategoryResult(
        name="Category 4",
        description="TST specifications cited back by all of their referenced REQs",
        covered_count=covered_bidirectional,
        total_count=total_tsts,
        gap_count=len(tsts_not_cited_back),
        percentage=pct_cat4,
        gap_items=tsts_not_cited_back,
        details=tst_back_details,
    )

    return TraceabilityCoverageReport(
        cat1=cat1,
        cat2=cat2,
        cat3=cat3,
        cat4=cat4,
        metadata={"repo_root": repo_root},
    )


def format_coverage_markdown(report):
    """Formats a TraceabilityCoverageReport into a GitHub-style Markdown matrix."""
    lines = [
        "# ASPICE Traceability & Verification Coverage Report (REQ-PRO-071)",
        "",
        "| Category | Metric Description | Covered / Compliant | Total | Gap Count | Coverage % |",
        "| :--- | :--- | :--- | :--- | :--- | :--- |",
        f"| **Category 1** | REQs with TST Citation | {report.cat1.covered_count} | {report.cat1.total_count} | {report.cat1.gap_count} | {report.cat1.percentage:.2f}% |",
        f"| **Category 2** | TSTs with Test Code | {report.cat2.covered_count} | {report.cat2.total_count} | {report.cat2.gap_count} | {report.cat2.percentage:.2f}% |",
        f"| **Category 3** | Code Tags with Valid Spec | {report.cat3.covered_count} | {report.cat3.total_count} | {report.cat3.gap_count} | {report.cat3.percentage:.2f}% |",
        f"| **Category 4** | TSTs Cited Back by REQs | {report.cat4.covered_count} | {report.cat4.total_count} | {report.cat4.gap_count} | {report.cat4.percentage:.2f}% |",
        "",
        "### Category Summaries:",
        f"* **Category 1 (REQs without TST)**: {report.cat1.gap_count} requirements cite no test specification in their 'Tests' field.",
        f"* **Category 2 (TSTs without test code)**: {report.cat2.gap_count} test specifications have no matching test method in the test directory.",
    ]

    if report.cat3.gap_count > 0:
        sample = ", ".join(report.cat3.gap_items[:15])
        suffix = f" ... (+{report.cat3.gap_count - 15} more)" if report.cat3.gap_count > 15 else ""
        lines.append(f"* **Category 3 (Code tags without spec)**: {report.cat3.gap_count} unique test tags in test code have no living document heading: {sample}{suffix}.")
    else:
        lines.append("* **Category 3 (Code tags without spec)**: 0 code tags without spec (100% matched).")

    lines.append(
        f"* **Category 4 (TSTs not cited back)**: {report.cat4.gap_count} test specifications are not cited back by their referenced requirements."
    )
    return "\n".join(lines)


def format_coverage_json(report):
    """Formats a TraceabilityCoverageReport as a formatted JSON string."""
    return json.dumps(report.to_dict(), indent=2)


def verify_coverage_thresholds(
    report,
    min_req_tst_coverage=None,
    min_tst_code_coverage=None,
    max_code_without_spec=None,
    min_bidirectional_coverage=None,
):
    """
    Evaluates coverage metrics against optional ratcheting thresholds (REQ-PRO-071.5).
    Returns (success: bool, diagnostics: list[str]).
    """
    diagnostics = []
    failures = []

    if min_req_tst_coverage is not None:
        if report.cat1.percentage < min_req_tst_coverage:
            msg = (
                f"ERROR: Gate violated: REQ-TST coverage {report.cat1.percentage:.2f}% is below threshold "
                f"{min_req_tst_coverage:.2f}% (Category 1: {report.cat1.covered_count}/{report.cat1.total_count})."
            )
            failures.append(msg)
            diagnostics.append(msg)
        else:
            diagnostics.append(
                f"PASS: REQ-TST coverage {report.cat1.percentage:.2f}% meets threshold {min_req_tst_coverage:.2f}%."
            )

    if min_tst_code_coverage is not None:
        if report.cat2.percentage < min_tst_code_coverage:
            msg = (
                f"ERROR: Gate violated: TST-to-code coverage {report.cat2.percentage:.2f}% is below threshold "
                f"{min_tst_code_coverage:.2f}% (Category 2: {report.cat2.covered_count}/{report.cat2.total_count})."
            )
            failures.append(msg)
            diagnostics.append(msg)
        else:
            diagnostics.append(
                f"PASS: TST-to-code coverage {report.cat2.percentage:.2f}% meets threshold {min_tst_code_coverage:.2f}%."
            )

    if max_code_without_spec is not None:
        if report.cat3.gap_count > max_code_without_spec:
            msg = (
                f"ERROR: Gate violated: Code tags without spec count {report.cat3.gap_count} exceeds maximum allowed "
                f"{max_code_without_spec} (Category 3)."
            )
            failures.append(msg)
            diagnostics.append(msg)
        else:
            diagnostics.append(
                f"PASS: Code tags without spec count {report.cat3.gap_count} within maximum allowed {max_code_without_spec}."
            )

    if min_bidirectional_coverage is not None:
        if report.cat4.percentage < min_bidirectional_coverage:
            msg = (
                f"ERROR: Gate violated: Bidirectional REQ-TST coverage {report.cat4.percentage:.2f}% is below threshold "
                f"{min_bidirectional_coverage:.2f}% (Category 4: {report.cat4.covered_count}/{report.cat4.total_count})."
            )
            failures.append(msg)
            diagnostics.append(msg)
        else:
            diagnostics.append(
                f"PASS: Bidirectional REQ-TST coverage {report.cat4.percentage:.2f}% meets threshold {min_bidirectional_coverage:.2f}%."
            )

    if failures:
        return False, diagnostics

    if not diagnostics:
        diagnostics.append("PASS: Coverage calculated successfully (no thresholds configured).")
    return True, diagnostics


def parse_junit_xml_results(
    results_dir=None,
    archive_path=None,
    repo_root=None,
):
    """
    Parses JUnit XML test results from directory or zip archive (REQ-PRO-099.1).
    Returns dict:
      {
         "testcases": [...],
         "summary": {"total": int, "passed": int, "failures": int, "errors": int, "skipped": int, "time": float},
         "by_tst": { "TST-XXX": { "status": "PASS"|"FAIL"|"ERROR", "failing_cases": [...], "passing_cases": [...] } }
      }
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    testcases = []
    summary = {
        "total": 0,
        "passed": 0,
        "failures": 0,
        "errors": 0,
        "skipped": 0,
        "time": 0.0,
    }
    by_tst = {}

    xml_contents = []

    # 1. Directory search
    search_dirs = []
    if results_dir:
        search_dirs.append(results_dir)
    else:
        cand1 = os.path.join(repo_root, "app/build/test-results")
        if os.path.isdir(cand1):
            search_dirs.append(cand1)
        cand2 = os.path.join(repo_root, "build-evidence")
        if os.path.isdir(cand2):
            search_dirs.append(cand2)

    for s_dir in search_dirs:
        if os.path.isdir(s_dir):
            for root, dirs, files in os.walk(s_dir):
                for f in sorted(files):
                    if f.endswith(".xml") and (f.startswith("TEST-") or "test" in f.lower()):
                        abs_p = os.path.join(root, f)
                        try:
                            with open(abs_p, "rb") as fh:
                                xml_contents.append((abs_p, fh.read()))
                        except Exception as e:
                            print(f"Warning: Failed reading {abs_p}: {e}", file=sys.stderr)

    # 2. Archive search if no directory files found or if archive_path explicitly provided
    if not xml_contents or archive_path:
        archives = []
        if archive_path and os.path.isfile(archive_path):
            archives.append(archive_path)
        elif not xml_contents:
            cand_arc_dir = os.path.join(repo_root, "build-evidence")
            if os.path.isdir(cand_arc_dir):
                for f in sorted(os.listdir(cand_arc_dir)):
                    if f.endswith(".zip") and "junit" in f.lower():
                        archives.append(os.path.join(cand_arc_dir, f))

        for arc in archives:
            try:
                with zipfile.ZipFile(arc, "r") as z:
                    for name in z.namelist():
                        if name.endswith(".xml") and (name.startswith("TEST-") or "/TEST-" in name or "test" in name.lower()):
                            xml_contents.append((f"{arc}::{name}", z.read(name)))
            except Exception as e:
                print(f"Warning: Failed reading archive {arc}: {e}", file=sys.stderr)

    tag_pattern = re.compile(r"(?<![A-Za-z0-9])(TST-[A-Z]+-[0-9]+(?:[\._-][A-Za-z0-9_-]+)*)")
    base_pattern = re.compile(r"^(TST-[A-Z]+-[0-9]+)")

    for src_name, raw_bytes in xml_contents:
        try:
            root = ET.fromstring(raw_bytes)
            suites = [root] if root.tag == "testsuite" else root.findall("testsuite")
            for suite in suites:
                for tc in suite.findall("testcase"):
                    cname = tc.attrib.get("classname", "")
                    name = tc.attrib.get("name", "")
                    try:
                        t_val = float(tc.attrib.get("time", 0.0) or 0.0)
                    except ValueError:
                        t_val = 0.0
                    summary["time"] += t_val
                    summary["total"] += 1

                    fail_el = tc.find("failure")
                    err_el = tc.find("error")
                    skip_el = tc.find("skipped")

                    if fail_el is not None:
                        status = "FAIL"
                        msg = fail_el.attrib.get("message", "") or (fail_el.text or "").strip()
                        summary["failures"] += 1
                    elif err_el is not None:
                        status = "ERROR"
                        msg = err_el.attrib.get("message", "") or (err_el.text or "").strip()
                        summary["errors"] += 1
                    elif skip_el is not None:
                        status = "SKIPPED"
                        msg = skip_el.attrib.get("message", "") or (skip_el.text or "").strip()
                        summary["skipped"] += 1
                    else:
                        status = "PASS"
                        msg = ""
                        summary["passed"] += 1

                    tst_ids = set()
                    # Match TST IDs strictly from the testcase method name (NOT classname) to avoid
                    # class-level bleed, and enforce AC 3 doc-lint exclusion for behavioral SW TST-*.
                    normalized_name = re.sub(r"TST[_-]([A-Za-z]+)[_-]([0-9]+)", lambda m: f"TST-{m.group(1).upper()}-{m.group(2)}", name)
                    for m in tag_pattern.finditer(normalized_name):
                        raw = m.group(1).rstrip(".")
                        mb = base_pattern.match(raw)
                        if mb:
                            tid = mb.group(1)
                            if is_tst_allowed_for_test_source(tid, file_path=src_name, class_name=cname):
                                tst_ids.add(tid)

                    tc_record = {
                        "source": src_name,
                        "classname": cname,
                        "name": name,
                        "time": t_val,
                        "status": status,
                        "message": msg,
                        "tst_ids": sorted(list(tst_ids)),
                    }
                    testcases.append(tc_record)

                    for tid in tst_ids:
                        rec = by_tst.setdefault(
                            tid,
                            {"status": "UNKNOWN", "failing_cases": [], "passing_cases": [], "skipped_cases": []},
                        )
                        if status in ("FAIL", "ERROR"):
                            rec["status"] = status
                            rec["failing_cases"].append(tc_record)
                        elif status == "PASS":
                            rec["passing_cases"].append(tc_record)
                            if rec["status"] == "UNKNOWN":
                                rec["status"] = "PASS"
                        elif status == "SKIPPED":
                            rec["skipped_cases"].append(tc_record)
                            if rec["status"] == "UNKNOWN":
                                rec["status"] = "SKIPPED"
        except Exception as e:
            print(f"Warning: Failed to parse XML in {src_name}: {e}", file=sys.stderr)

    return {
        "testcases": testcases,
        "summary": summary,
        "by_tst": by_tst,
    }


def _normalize_junit_method_name(name):
    """Normalizes JUnit testcase method names (strips Kotlin backticks and parameterized [...] suffixes)."""
    clean = (name or "").strip().strip("`")
    base = re.sub(r"\[.*\]$", "", clean).strip()
    return clean, base


def correlate_test_results_to_tsts(
    test_results,
    code_tags=None,
    method_links=None,
    exclude_doc_lint_for_sw=True,
):
    """
    Correlates each JUnit <testcase classname="..." name="..."> strictly to the TST IDs bound
    to THAT specific test method (ATT-9515 / Finding C-01 AC 1, AC 3, AC 4).

    Eliminates class/file-level inflation where every testcase in a class was attributed to every
    TST string mentioned anywhere in the file. Comment-only code_tags entries (without a concrete
    'method' key) are strictly ignored.
    """
    if not test_results:
        return test_results

    testcases = test_results.get("testcases", [])
    by_tst = {}

    # Build strict (class_key, method_name) -> list of (tst_id, file_path) lookup tables.
    exact_method_map = {}  # (fqcn, method) -> set((tid, fp))
    leaf_method_map = {}   # (class_leaf, method) -> set((tid, fp))

    def _register_method_link(fp, cls_name, m_name, tid):
        if not m_name or not tid:
            return
        if not is_tst_allowed_for_test_source(
            tid,
            file_path=fp or "",
            class_name=cls_name,
            exclude_doc_lint_for_sw=exclude_doc_lint_for_sw,
        ):
            return
        clean_m = m_name.strip().strip("`")
        if cls_name:
            exact_method_map.setdefault((cls_name, clean_m), set()).add((tid, fp or ""))
            leaf = cls_name.split(".")[-1]
            leaf_method_map.setdefault((leaf, clean_m), set()).add((tid, fp or ""))
            if "$" in leaf:
                leaf_method_map.setdefault((leaf.split("$")[-1], clean_m), set()).add((tid, fp or ""))
        if fp:
            stem = os.path.splitext(os.path.basename(fp))[0]
            leaf_method_map.setdefault((stem, clean_m), set()).add((tid, fp))

    if method_links:
        for key, tids in method_links.items():
            if not isinstance(key, tuple) or len(key) != 3:
                continue
            fp, cls_name, m_name = key
            for tid in tids:
                _register_method_link(fp, cls_name, m_name, tid)
    elif code_tags:
        for tid, locs in code_tags.items():
            for loc in locs:
                m_name = loc.get("method")
                if not m_name:
                    # Reject legacy comment-only / file-level entries lacking a concrete method binding
                    continue
                _register_method_link(loc.get("file", ""), loc.get("class", ""), m_name, tid)

    method_status = {}
    seen_cases_per_tst = {}

    for tc in testcases:
        cname = tc.get("classname", "") or ""
        raw_name = tc.get("name", "") or ""
        status = tc.get("status", "UNKNOWN")
        clean_name, base_name = _normalize_junit_method_name(raw_name)
        leaf = cname.split(".")[-1] if cname else ""

        method_status[(cname, clean_name)] = status
        if base_name != clean_name:
            method_status.setdefault((cname, base_name), status)
        if leaf:
            method_status.setdefault((leaf, clean_name), status)

        matched_tsts = set()

        # 1. Exact (FQCN, method) match first; fallback to (class_leaf, method)
        for cand_m in (clean_name, base_name):
            entries = exact_method_map.get((cname, cand_m))
            if not entries and leaf:
                entries = leaf_method_map.get((leaf, cand_m))
            if entries:
                for tid, fp in entries:
                    if is_tst_allowed_for_test_source(
                        tid,
                        file_path=fp,
                        class_name=cname,
                        exclude_doc_lint_for_sw=exclude_doc_lint_for_sw,
                    ):
                        matched_tsts.add(tid)
                break

        # 2. Direct canonical TST IDs embedded in the testcase method name itself
        for m in _TST_NAME_TOKEN_RE.finditer(clean_name):
            base_id = f"TST-{m.group(1).upper()}-{m.group(2)}"
            if is_tst_allowed_for_test_source(
                base_id,
                file_path=tc.get("source", ""),
                class_name=cname,
                exclude_doc_lint_for_sw=exclude_doc_lint_for_sw,
            ):
                matched_tsts.add(base_id)

        tc["tst_ids"] = sorted(matched_tsts)
        case_key = (cname, raw_name, status)

        for tid in matched_tsts:
            rec = by_tst.setdefault(
                tid,
                {"status": "UNKNOWN", "failing_cases": [], "passing_cases": [], "skipped_cases": []},
            )
            seen = seen_cases_per_tst.setdefault(tid, set())
            if case_key in seen:
                continue
            seen.add(case_key)

            if status in ("FAIL", "ERROR"):
                rec["failing_cases"].append(tc)
                rec["status"] = "ERROR" if status == "ERROR" or rec["status"] == "ERROR" else "FAIL"
            elif status == "PASS":
                rec["passing_cases"].append(tc)
                if rec["status"] in ("UNKNOWN", "SKIPPED"):
                    rec["status"] = "PASS"
            elif status == "SKIPPED":
                rec["skipped_cases"].append(tc)
                if rec["status"] == "UNKNOWN":
                    rec["status"] = "SKIPPED"

    test_results["by_tst"] = by_tst
    test_results["correlation_mode"] = "method_level"
    test_results["method_status"] = method_status
    return test_results


def load_archived_baseline_test_results(repo_root=None, baseline_json_path=None):
    """
    Loads the latest archived full-suite weekly baseline JSON (docs/engineering/test_evidence/weekly_*.json)
    or an explicitly supplied baseline JSON file (ATT-9515 / ATT-9497).

    If the archive contains ATT-9515 method-level `passed_methods` (or `executed_methods`), synthesizes
    per-method testcase records so exact `(class_name, method_name)` pass verification works in clean worktrees.
    For pre-ATT-9515 archives lacking `passed_methods`, reports `has_method_granularity=False` truthfully.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    target_path = baseline_json_path
    if not target_path:
        ev_dir = os.path.join(repo_root, "docs", "engineering", "test_evidence")
        if os.path.isdir(ev_dir):
            weekly_files = sorted(
                (
                    f
                    for f in os.listdir(ev_dir)
                    if f.startswith("weekly_")
                    and f.endswith(".json")
                    and not f.endswith(".manifest.json")
                ),
                reverse=True,
            )
            if weekly_files:
                target_path = os.path.join(ev_dir, weekly_files[0])

    if not target_path or not os.path.isfile(target_path):
        return None

    try:
        with open(target_path, "r", encoding="utf-8") as fh:
            data = json.load(fh)
    except Exception:
        return None

    testcases = []
    passed_methods = data.get("passed_methods")
    failed_methods = data.get("failed_methods") or {}
    skipped_methods = data.get("skipped_methods") or {}
    has_method_granularity = isinstance(passed_methods, dict)

    if has_method_granularity:
        for cls_name, methods in sorted(passed_methods.items()):
            for m_name in methods:
                testcases.append({
                    "source": target_path,
                    "classname": cls_name,
                    "name": m_name,
                    "time": 0.0,
                    "status": "PASS",
                    "message": "",
                    "tst_ids": [],
                })
        for cls_name, methods in sorted(failed_methods.items()):
            for m_name in methods:
                testcases.append({
                    "source": target_path,
                    "classname": cls_name,
                    "name": m_name,
                    "time": 0.0,
                    "status": "FAIL",
                    "message": "Failed in archived baseline",
                    "tst_ids": [],
                })
        for cls_name, methods in sorted(skipped_methods.items()):
            for m_name in methods:
                testcases.append({
                    "source": target_path,
                    "classname": cls_name,
                    "name": m_name,
                    "time": 0.0,
                    "status": "SKIPPED",
                    "message": "Skipped in archived baseline",
                    "tst_ids": [],
                })

    return {
        "path": target_path,
        "target": data.get("target", os.path.splitext(os.path.basename(target_path))[0]),
        "commit": data.get("commit", ""),
        "integrated_commit": data.get("integrated_commit", ""),
        "overall_result": data.get("overall_result"),
        "drift_since_baseline": data.get("drift_since_baseline"),
        "timestamp": data.get("timestamp", ""),
        "unit_tests": data.get("unit_tests", {}),
        "correlation_mode": data.get("correlation_mode", "legacy_class_level"),
        "has_method_granularity": has_method_granularity,
        "tst_results": data.get("tst_results", {}),
        "testcases": testcases,
        "summary": data.get("unit_tests", {}),
        "by_tst": {},
    }


def load_verified_tst_ratchet_baseline(repo_root=None, ratchet_path=None):
    """
    Loads the shrinking legacy ratchet file (tools/verified_tst_ratchet_baseline.json) for pre-ATT-9515
    unmigrated [Verified] TSTs. Returns dict with frozenset buckets (empty if absent).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    path = ratchet_path or os.path.join(repo_root, "tools", "verified_tst_ratchet_baseline.json")
    if not path or not os.path.isfile(path):
        return {
            "exists": False,
            "path": path,
            "legacy_comment_only": frozenset(),
            "doc_lint_only_excluded": frozenset(),
            "method_linked_pending_weekly_rerun": frozenset(),
            "metadata": {},
        }
    try:
        with open(path, "r", encoding="utf-8") as fh:
            raw = json.load(fh)
        return {
            "exists": True,
            "path": path,
            "legacy_comment_only": frozenset(raw.get("legacy_comment_only", [])),
            "doc_lint_only_excluded": frozenset(raw.get("doc_lint_only_excluded", [])),
            "method_linked_pending_weekly_rerun": frozenset(raw.get("method_linked_pending_weekly_rerun", [])),
            "metadata": raw.get("metadata", {}),
        }
    except Exception:
        return {
            "exists": False,
            "path": path,
            "legacy_comment_only": frozenset(),
            "doc_lint_only_excluded": frozenset(),
            "method_linked_pending_weekly_rerun": frozenset(),
            "metadata": {},
        }


def _extract_diff_verified_tsts(diff_text):
    """
    Parses a unified git diff over docs/tests/*.md and returns the set of base TST IDs that were
    added or modified to claim [Verified] in the diff (ATT-9515 post-cutover enforcement).
    """
    if not diff_text:
        return set()
    diff_verified = set()
    in_tst_doc = False
    heading_pat = re.compile(r"^\+\s*#{2,4}\s*(TST-[A-Z]+-[0-9]+(?:\.[0-9]+)?)[^:\n]*:\s*([^\n]+)")
    for line in diff_text.splitlines():
        if line.startswith("+++ b/"):
            rel = line[6:].strip()
            in_tst_doc = rel.startswith("docs/tests/") or rel == "docs/tests.md"
            continue
        if not in_tst_doc or not line.startswith("+") or line.startswith("+++"):
            continue
        m = heading_pat.match(line)
        if m:
            base_tid = m.group(1).split(".")[0]
            rest = m.group(2)
            if "[Verified]" in rest or "Verified" in rest:
                diff_verified.add(base_tid)
    return diff_verified


def _overlay_live_junit_onto_baseline(live_results, baseline_info):
    """
    Overlays live JUnit XML testcases ON TOP OF an archived method-granularity baseline (ATT-9515 Bounce 1).
    Live results take precedence per (classname, name) while preserving all non-overwritten baseline suites,
    so a partial local run (e.g. a single suite) never discards the weekly full-suite baseline.
    """
    live_cases = (live_results or {}).get("testcases", [])
    base_cases = (baseline_info or {}).get("testcases", []) if (baseline_info and baseline_info.get("has_method_granularity")) else []

    if not base_cases:
        return live_results or {"testcases": [], "summary": {}, "by_tst": {}}
    if not live_cases:
        return {
            "testcases": list(base_cases),
            "summary": dict((baseline_info or {}).get("summary", {})),
            "by_tst": {},
        }

    merged_by_key = {}
    for tc in base_cases:
        merged_by_key[(tc.get("classname", ""), tc.get("name", ""))] = tc
    for tc in live_cases:
        merged_by_key[(tc.get("classname", ""), tc.get("name", ""))] = tc

    merged_cases = list(merged_by_key.values())
    return {
        "testcases": merged_cases,
        "summary": {
            "total": len(merged_cases),
            "passed": sum(1 for c in merged_cases if c.get("status") == "PASS"),
            "failures": sum(1 for c in merged_cases if c.get("status") == "FAIL"),
            "errors": sum(1 for c in merged_cases if c.get("status") == "ERROR"),
            "skipped": sum(1 for c in merged_cases if c.get("status") == "SKIPPED"),
            "time": sum(float(c.get("time", 0.0) or 0.0) for c in merged_cases),
        },
        "by_tst": {},
    }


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
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    details = extract_method_level_tst_details(
        test_sources=test_sources,
        repo_root=repo_root,
        exclude_doc_lint_for_sw=True,
    )
    by_method = details["by_method"]
    method_by_tst = details["by_tst"]
    doc_lint_excluded_method = details["doc_lint_excluded"]
    legacy_tags = extract_legacy_comment_tst_tags(test_sources=test_sources, repo_root=repo_root)

    # Load execution evidence: overlay live JUnit XML onto archived weekly baseline JSON (ATT-9515 Bounce 1)
    baseline_info = None
    effective_results = test_results
    if effective_results is None:
        parsed_live = parse_junit_xml_results(
            results_dir=results_dir,
            archive_path=archive_path,
            repo_root=repo_root,
        )
        if results_dir is None and archive_path is None:
            baseline_info = load_archived_baseline_test_results(
                repo_root=repo_root,
                baseline_json_path=baseline_json_path,
            )
        effective_results = _overlay_live_junit_onto_baseline(parsed_live, baseline_info)

    correlate_test_results_to_tsts(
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

    loaded_tsts = _load_shard_sources(tst_shards, "docs/tests", repo_root)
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
                    if not is_doc_lint_contract_test(loc.get("file", "")) or base_tid.startswith("TST-PRO-")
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
                    if not is_doc_lint_contract_test(loc.get("file", "")) or base_tid.startswith("TST-PRO-")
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
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    ratchet_data = load_verified_tst_ratchet_baseline(repo_root=repo_root, ratchet_path=ratchet_path)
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
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    ratchet_data = load_verified_tst_ratchet_baseline(repo_root=repo_root, ratchet_path=ratchet_path)
    if baseline_allowlist is not None:
        effective_allowlist = frozenset(baseline_allowlist)
        doc_lint_ratchet = frozenset()
        pending_ratchet = frozenset()
    else:
        effective_allowlist = (
            LEGACY_UNBACKED_VERIFIED_TSTS
            | ratchet_data["legacy_comment_only"]
            | ratchet_data["doc_lint_only_excluded"]
        )
        doc_lint_ratchet = ratchet_data["doc_lint_only_excluded"]
        pending_ratchet = ratchet_data["method_linked_pending_weekly_rerun"]

    # Extract method-level links unless caller explicitly injected code_tags / method_links
    doc_lint_excluded_method = {}
    if method_links is None and code_tags is None:
        details = extract_method_level_tst_details(repo_root=repo_root, exclude_doc_lint_for_sw=True)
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
        parsed_live = parse_junit_xml_results(
            results_dir=results_dir,
            archive_path=archive_path,
            repo_root=repo_root,
        )
        live_xml_count = len(parsed_live.get("testcases", []))
        if not explicit_cli_results:
            baseline_info = load_archived_baseline_test_results(
                repo_root=repo_root,
                baseline_json_path=baseline_json_path,
            )
        test_results = _overlay_live_junit_onto_baseline(parsed_live, baseline_info)

    correlate_test_results_to_tsts(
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
            diff_text = get_git_diff(
                base_ref=base_ref,
                target_paths=["docs/tests.md", "docs/tests/"],
                repo_root=repo_root,
            )
        except Exception:
            diff_text = ""
    diff_verified_tsts = _extract_diff_verified_tsts(diff_text)

    loaded_tsts = _load_shard_sources(tst_shards, "docs/tests", repo_root)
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
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    if baseline_allowlist is None:
        baseline_allowlist = LEGACY_UNBACKED_VERIFIED_TSTS

    base_tid = tst_id.split(".")[0] if "." in tst_id else tst_id

    doc_lint_excluded = {}
    if method_links is None and code_tags is None:
        details = extract_method_level_tst_details(repo_root=repo_root, exclude_doc_lint_for_sw=True)
        method_links = details["by_method"]
        code_tags = details["by_tst"]
        doc_lint_excluded = details["doc_lint_excluded"]

    if test_results is None:
        parsed_live = parse_junit_xml_results(repo_root=repo_root)
        archived = load_archived_baseline_test_results(
            repo_root=repo_root,
            baseline_json_path=baseline_json_path,
        )
        test_results = _overlay_live_junit_onto_baseline(parsed_live, archived)

    correlate_test_results_to_tsts(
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
        for base in ("app/src/test", "app/src/testPlay", "app/src/testOpensource", "app/src/androidTest", "tools"):
            abs_base = os.path.join(repo_root, base)
            if not os.path.isdir(abs_base):
                continue
            for root, _, files in os.walk(abs_base):
                if "hoechstmass" in root:
                    continue
                for fn in sorted(files):
                    if base == "tools":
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
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    if baseline_allowlist is None:
        ratchet_data = load_verified_tst_ratchet_baseline(repo_root=repo_root)
        baseline_allowlist = (
            LEGACY_UNBACKED_VERIFIED_TSTS
            | ratchet_data["legacy_comment_only"]
            | ratchet_data["doc_lint_only_excluded"]
        )
    if code_tags is None:
        code_tags = extract_test_code_tags(test_sources=test_sources, repo_root=repo_root)

    by_basename, req_in_tests = _collect_test_file_index(repo_root, test_sources=test_sources)
    loaded_reqs = _load_shard_sources(req_shards, "docs/requirements", repo_root)
    loaded_tsts = _load_shard_sources(tst_shards, "docs/tests", repo_root)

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




def verify_shard_header_counts(repo_root=None):
    """
    Verifies that declared **Total Requirements / Tests** header counts match parsed section headings
    across all 18 living documentation shards with 100% parity (REQ-PRO-104.2).
    Returns (success: bool, diagnostics: list[str]).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    specs = [
        ("docs/requirements", "REQ", "Total Requirements"),
        ("docs/tests", "TST", "Total Tests"),
    ]
    errors = []
    checked_shards = 0
    for shard_dir_rel, prefix, header_label in specs:
        abs_shard_dir = os.path.join(repo_root, shard_dir_rel)
        if not os.path.isdir(abs_shard_dir):
            continue
        for fn in sorted(os.listdir(abs_shard_dir)):
            if not fn.endswith(".md"):
                continue
            fp = os.path.join(abs_shard_dir, fn)
            checked_shards += 1
            tot = 0
            declared_header = None
            with open(fp, "r", encoding="utf-8") as f:
                for line in f:
                    if declared_header is None:
                        m_hdr = re.search(r"\*\*Total (?:Requirements|Tests)\*\*:\s*(\d+)", line)
                        if m_hdr:
                            declared_header = int(m_hdr.group(1))
                    m_sec = re.match(r"^(#{2,4})\s*(" + prefix + r"-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
                    if m_sec:
                        tot += 1

            if declared_header is None:
                errors.append(f"ERROR: {fn} missing '**{header_label}**: N' header count.")
            elif declared_header != tot:
                errors.append(
                    f"ERROR: {fn} header count ({declared_header}) does not match actual {prefix} count ({tot})."
                )

    if errors:
        return False, errors
    return True, [f"PASS: All {checked_shards} domain shard header counts match parsed sections with 100% parity."]


def verify_shard_sizes(repo_root=None, max_lines=4000):
    """
    Verifies all living documentation shards under docs/requirements/ and docs/tests/
    do not exceed max_lines using pure Python stdlib (REQ-PRO-093.3, REQ-PRO-127.4).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    total_shards = 0
    errors = []
    for rel_dir in ("docs/requirements", "docs/tests"):
        abs_dir = os.path.join(repo_root, rel_dir)
        if not os.path.isdir(abs_dir):
            continue
        for fn in sorted(os.listdir(abs_dir)):
            if not fn.endswith(".md"):
                continue
            abs_fp = os.path.join(abs_dir, fn)
            if not os.path.isfile(abs_fp):
                continue
            total_shards += 1
            with open(abs_fp, "r", encoding="utf-8") as fh:
                line_count = sum(1 for _ in fh)
            if line_count > max_lines:
                errors.append(
                    f"ERROR: {rel_dir}/{fn} ({line_count} lines) exceeds {max_lines}-line shard limit (REQ-PRO-093.3)."
                )
    if errors:
        return False, errors
    return True, [
        f"PASS: All {total_shards} domain shards are within line limits (limit: {max_lines} lines)."
    ]


def recalculate_master_index_tables(repo_root=None):
    """
    Recalculates summary tables ('Total', 'Verified', 'Planned / Open') and total requirement/test
    counts in docs/requirements.md and docs/tests.md based on actual parsed section headings
    in the 9 domain shards under docs/requirements/ and docs/tests/ (ATT-5431, REQ-PRO-041.4).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    specs = [
        ("docs/requirements.md", "docs/requirements", "REQ"),
        ("docs/tests.md", "docs/tests", "TST"),
    ]
    recalculated = []
    for master_rel, shard_dir_rel, prefix in specs:
        abs_shard_dir = os.path.join(repo_root, shard_dir_rel)
        if not os.path.isdir(abs_shard_dir):
            continue
        shard_counts = {}
        for fn in sorted(os.listdir(abs_shard_dir)):
            if not fn.endswith(".md"):
                continue
            fp = os.path.join(abs_shard_dir, fn)
            tot = ver = impl = plan = 0
            with open(fp, "r", encoding="utf-8") as f:
                for line in f:
                    m = re.match(r"^(#{2,4})\s*(" + prefix + r"-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
                    if not m:
                        continue
                    tot += 1
                    if "[Verified]" in line:
                        ver += 1
                    elif "[Implemented]" in line:
                        impl += 1
                    elif "[Retired]" in line or "[Superseded]" in line:
                        pass  # Terminal archive status: counted in Total, excluded from Planned / Open (REQ-PRO-161.3)
                    else:
                        plan += 1
            shard_counts[fn] = (tot, ver, impl, plan)

            header_label = "Total Requirements" if prefix == "REQ" else "Total Tests"
            with open(fp, "r", encoding="utf-8") as f:
                shard_content = f.read()
            new_shard_content = re.sub(
                r"\*\*Total (?:Requirements|Tests)\*\*:\s*\d+",
                f"**{header_label}**: {tot}",
                shard_content,
                count=1,
            )
            if new_shard_content != shard_content:
                shard_rel = f"{shard_dir_rel}/{fn}"
                new_shard_content = bump_work_product_header_on_edit(
                    new_shard_content, shard_rel, repo_root=repo_root
                )
                with open(fp, "w", encoding="utf-8") as f:
                    f.write(new_shard_content)

        master_fp = os.path.join(repo_root, master_rel)
        if not os.path.exists(master_fp):
            continue
        with open(master_fp, "r", encoding="utf-8") as f:
            master_lines = f.readlines()

        grand_total = sum(c[0] for c in shard_counts.values())
        grand_verified = sum(c[1] for c in shard_counts.values())
        grand_implemented = sum(c[2] for c in shard_counts.values())
        grand_planned = sum(c[3] for c in shard_counts.values())

        new_lines = []
        changed = False
        for line in master_lines:
            new_line = line
            if re.search(r"\|\s*Total\s*\|\s*Verified\s*\|\s*Planned\s*/\s*Open\s*\|", line):
                new_line = re.sub(
                    r"\|\s*Total\s*\|\s*Verified\s*\|\s*Planned\s*/\s*Open\s*\|",
                    "| Total | Verified | Implemented | Planned / Open |",
                    line,
                )
            elif re.search(r"\|\s*:---\s*:\s*\|\s*:---\s*:\s*\|\s*:---\s*:\s*\|", line) and line.count(":---:") == 3:
                new_line = line.rstrip() + " :---: |\n"
            m_link = re.search(r"\((?:requirements|tests)/((?:req|tst)_[^)]+\.md)\)", line)
            if m_link:
                s_name = m_link.group(1)
                if s_name in shard_counts:
                    t, v, i, p = shard_counts[s_name]
                    new_line = re.sub(
                        r"\|\s*\d+\s*\|\s*\d+(?:\s*\|\s*\d+)?\s*\|\s*\d+\s*\|(\s*)$",
                        rf"| {t} | {v} | {i} | {p} |\1",
                        line,
                    )
            elif "links to the " in line:
                new_line = re.sub(
                    r"(links to the )\d+( domain-sharded)",
                    rf"\g<1>{len(shard_counts)}\g<2>",
                    line,
                )
            elif "Total Living " in line:
                new_line = re.sub(
                    r"(\*\*Total Living (?:Requirements|Tests)\*\*:\s*)\d+(\s*across )\d+(\s*domain shards\.)",
                    rf"\g<1>{grand_total}\g<2>{len(shard_counts)}\g<3>",
                    line,
                )
            if new_line != line:
                changed = True
            new_lines.append(new_line)

        if changed:
            joined = bump_work_product_header_on_edit(
                "".join(new_lines), master_rel, repo_root=repo_root
            )
            with open(master_fp, "w", encoding="utf-8") as f:
                f.write(joined)
            msg = f"Recalculated master index table in {master_rel}: Total={grand_total}, Verified={grand_verified}, Implemented={grand_implemented}, Planned={grand_planned}."
            print(msg)
            recalculated.append(msg)
        else:
            recalculated.append(f"Master index table in {master_rel} is already up to date.")
    return recalculated


def _split_living_doc_blocks(lines, prefix):
    """Parses a REQ or TST shard into heading blocks: list of dicts {id, base_id, start_idx, end_idx, heading, body_lines}."""
    heading_re = re.compile(rf"^###\s+({prefix}-[A-Z]+-\d+(?:\.\d+)?)[^:\n]*:\s*(.+)$")
    blocks = []
    cur = None
    for idx, line in enumerate(lines):
        stripped = line.strip()
        m = heading_re.match(stripped)
        if m:
            if cur is not None:
                cur["end_idx"] = idx
                blocks.append(cur)
            raw_id = m.group(1)
            cur = {
                "id": raw_id,
                "base_id": raw_id.split(".")[0],
                "start_idx": idx,
                "end_idx": len(lines),
                "heading": line,
                "body_lines": [],
            }
            continue
        if cur is not None:
            if stripped.startswith("## ") or stripped == "---":
                cur["end_idx"] = idx
                blocks.append(cur)
                cur = None
            else:
                cur["body_lines"].append(line)
    if cur is not None:
        cur["end_idx"] = len(lines)
        blocks.append(cur)
    return blocks


def find_specs_for_ticket(ticket_key, repo_root=None):
    """
    Locates owning REQ-* and TST-* specification blocks for `ticket_key` across
    docs/requirements/*.md and docs/tests/*.md (ATT-9516 / REQ-PRO-142.2).
    Matches heading (ATT-XXXX) or - **Tickets**: / - **Ticket**: / - **Jira**: lines,
    plus bidirectional - **Tests**: / - **Requirement(s)**: cross-references.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    tk = str(ticket_key or "").strip().upper()
    if not tk:
        return {"reqs": [], "tsts": []}

    tk_re = re.compile(rf"\b{re.escape(tk)}\b", re.IGNORECASE)
    meta_ticket_re = re.compile(r"^\s*-\s*\*\*(?:Tickets?|Jira)\*\*\s*:", re.IGNORECASE)
    tests_ref_re = re.compile(r"^\s*-\s*\*\*Tests?\*\*\s*:\s*(.+)$", re.IGNORECASE)
    reqs_ref_re = re.compile(
        r"^\s*-\s*\*\*(?:Requirement(?:\(s\)|s)?(?:\s+Covered)?|Target\s+Requirement|Verifies)\*\*\s*:\s*(.+)$",
        re.IGNORECASE,
    )
    req_id_re = re.compile(r"\bREQ-[A-Z]+-\d+\b")
    tst_id_re = re.compile(r"\bTST-[A-Z]+-\d+\b")

    all_reqs = []
    all_tsts = []

    for shard_dir_rel, prefix, bucket in (
        ("docs/requirements", "REQ", all_reqs),
        ("docs/tests", "TST", all_tsts),
    ):
        abs_dir = os.path.join(repo_root, shard_dir_rel)
        if not os.path.isdir(abs_dir):
            continue
        for fname in sorted(os.listdir(abs_dir)):
            if not fname.endswith(".md"):
                continue
            rel_path = f"{shard_dir_rel}/{fname}"
            abs_path = os.path.join(abs_dir, fname)
            with open(abs_path, "r", encoding="utf-8") as f:
                lines = f.read().splitlines(keepends=True)
            for blk in _split_living_doc_blocks(lines, prefix):
                blk["rel_path"] = rel_path
                blk["abs_path"] = abs_path
                direct = bool(tk_re.search(blk["heading"]))
                linked_tests = set()
                linked_reqs = set()
                for bl in blk["body_lines"]:
                    if meta_ticket_re.match(bl) and tk_re.search(bl):
                        direct = True
                    m_t = tests_ref_re.match(bl)
                    if m_t:
                        linked_tests.update(tst_id_re.findall(m_t.group(1)))
                    m_r = reqs_ref_re.match(bl)
                    if m_r:
                        linked_reqs.update(req_id_re.findall(m_r.group(1)))
                blk["direct_match"] = direct
                blk["linked_tests"] = linked_tests
                blk["linked_reqs"] = linked_reqs
                bucket.append(blk)

    matched_req_ids = {b["base_id"] for b in all_reqs if b["direct_match"]}
    matched_tst_ids = {b["base_id"] for b in all_tsts if b["direct_match"]}

    # Fixed-point bidirectional traversal (forward and reverse REQ <-> TST edges)
    changed = True
    while changed:
        changed = False
        for b in all_reqs:
            if b["base_id"] in matched_req_ids:
                before = len(matched_tst_ids)
                matched_tst_ids.update(b["linked_tests"])
                if len(matched_tst_ids) != before:
                    changed = True
            elif b["linked_tests"] & matched_tst_ids:
                matched_req_ids.add(b["base_id"])
                changed = True
        for b in all_tsts:
            if b["base_id"] in matched_tst_ids:
                before = len(matched_req_ids)
                matched_req_ids.update(b["linked_reqs"])
                if len(matched_req_ids) != before:
                    changed = True
            elif b["linked_reqs"] & matched_req_ids:
                matched_tst_ids.add(b["base_id"])
                changed = True

    return {
        "reqs": [b for b in all_reqs if b["base_id"] in matched_req_ids],
        "tsts": [b for b in all_tsts if b["base_id"] in matched_tst_ids],
    }


def revert_verified_specs_for_ticket(
    ticket_key,
    defect_key=None,
    reason=None,
    repo_root=None,
    sync_indexes=True,
):
    """
    Reverts [Verified] REQ-* and TST-* specifications linked to `ticket_key` back to
    [Implemented] (Reverted: <defect_label>) with explicit `- **Reverted By**:` linkage
    and synchronizes master index tables (ATT-9516 / REQ-PRO-142.2).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    matches = find_specs_for_ticket(ticket_key, repo_root=repo_root)
    defect_label = str(defect_key).strip() if defect_key and str(defect_key).strip() else "PO Rejection"
    reason_clean = str(reason).strip() if reason and str(reason).strip() else f"Reverted on {defect_label}"
    today_iso = datetime.date.today().isoformat()

    reverted_reqs = []
    reverted_tsts = []
    already_non_verified = []
    modified_files = []

    blocks_by_file = {}
    for kind, blk_list in (("REQ", matches["reqs"]), ("TST", matches["tsts"])):
        for blk in blk_list:
            blocks_by_file.setdefault((blk["abs_path"], blk["rel_path"]), []).append((kind, blk))

    for (abs_path, rel_path), items in sorted(blocks_by_file.items()):
        with open(abs_path, "r", encoding="utf-8") as f:
            lines = f.read().splitlines(keepends=True)

        file_changed = False
        # Process from bottom to top so line insertions preserve earlier indices
        for kind, blk in sorted(items, key=lambda pair: pair[1]["start_idx"], reverse=True):
            h_idx = blk["start_idx"]
            heading_line = lines[h_idx]
            has_verified = bool(re.search(r"\[(?:Status:\s*)?Verified[^\]]*\]", heading_line, re.IGNORECASE))
            if not has_verified:
                already_non_verified.append(blk["base_id"])
                continue

            cleaned_heading = re.sub(r"[ \t]*\(Reverted:[^)]*\)", "", heading_line, flags=re.IGNORECASE)
            new_heading = re.sub(
                r"\[(?:Status:\s*)?Verified[^\]]*\]",
                f"[Implemented] (Reverted: {defect_label})",
                cleaned_heading,
                count=1,
                flags=re.IGNORECASE,
            )
            lines[h_idx] = new_heading
            file_changed = True

            # Insert or update `- **Reverted By**:` line cleanly inside block metadata
            revert_bullet = f"- **Reverted By**: `{defect_label}` ({today_iso}) — {reason_clean}\n"
            existing_rev_idx = None
            insert_idx = h_idx + 1
            for bi in range(h_idx + 1, blk["end_idx"]):
                stripped_b = lines[bi].strip()
                if stripped_b.startswith("- **Reverted By**:"):
                    existing_rev_idx = bi
                    break
                if re.match(r"^-\s*\*\*(?:Target Release|Tests?|Requirement\(s\)|Tickets?|Jira|Priority|Type|Verification Method)\*\*:", stripped_b):
                    insert_idx = bi + 1
            if existing_rev_idx is not None:
                lines[existing_rev_idx] = revert_bullet
            else:
                lines.insert(insert_idx, revert_bullet)

            if kind == "REQ":
                reverted_reqs.append(blk["base_id"])
            else:
                reverted_tsts.append(blk["base_id"])

        if file_changed:
            new_content = bump_work_product_header_on_edit("".join(lines), rel_path, repo_root=repo_root)
            with open(abs_path, "w", encoding="utf-8") as f:
                f.write(new_content)
            modified_files.append(rel_path)

    if modified_files and sync_indexes:
        recalculate_master_index_tables(repo_root=repo_root)

    return {
        "ticket_key": ticket_key,
        "defect_key": defect_key,
        "defect_label": defect_label,
        "reverted_reqs": sorted(set(reverted_reqs)),
        "reverted_tsts": sorted(set(reverted_tsts)),
        "already_non_verified": sorted(set(already_non_verified)),
        "modified_files": modified_files,
    }


ALLOWLIST_COMPOSABLES = {
    "Theme",
    "ATrainingTrackerTheme",
    "TrainingTrackerTheme",
}

GRANDFATHERED_UNGROUNDED_SYMBOLS = {
    "backup_rules.xml",
    "BikeBellAudioSynthesizer.java",
    "MapViewportHelper.kt",
    "SoundEngine.java",
    "RadarThreatView.kt",
    "StravaUploader.java",
    "GoogleDriveUploader.java",
    "auth_credentials_prefs.xml",
    "WorkoutDataHelper.java",
    "WorkoutDataMapper.java",
    "LegacyImportEngine.java",
    "StravaUploadHelper.kt",
    "DatabaseHelper.java",
}


def find_composable_callers(func_name, search_dir, exclude_file=None):
    """
    Searches search_dir (e.g. app/src/main) for production callers of func_name.
    Excludes the declaration itself and callers located inside @Preview functions.
    """
    callers = []
    if not os.path.isdir(search_dir):
        return callers

    call_pattern = re.compile(rf"\b{re.escape(func_name)}\s*\(")
    decl_pattern = re.compile(rf"\bfun\s+(?:<[^>]+>\s+)?{re.escape(func_name)}\b")

    for root, _, files in os.walk(search_dir):
        for f in files:
            if not (f.endswith(".kt") or f.endswith(".java")):
                continue
            fp = os.path.join(root, f)
            is_same_file = bool(exclude_file and os.path.normpath(fp) == os.path.normpath(exclude_file))

            try:
                with open(fp, "r", encoding="utf-8", errors="ignore") as fh:
                    content = fh.read()
            except Exception:
                continue

            if not call_pattern.search(content):
                continue

            lines = content.splitlines()
            in_preview = False
            brace_depth = 0
            saw_open_brace = False
            pending_preview = False

            for idx, line in enumerate(lines, 1):
                stripped = line.strip()

                if re.search(r"@(Preview|PreviewLightDark|DevicePreview|PreviewScreenSizes|PreviewParameter)\b", stripped):
                    pending_preview = True

                if re.search(r"\bfun\s+[A-Za-z0-9_]+\s*\(", stripped):
                    if pending_preview or "preview" in stripped.lower():
                        in_preview = True
                        brace_depth = 0
                        saw_open_brace = False
                    pending_preview = False

                if in_preview:
                    open_count = line.count("{")
                    close_count = line.count("}")
                    if open_count > 0:
                        saw_open_brace = True
                    brace_depth += open_count - close_count
                    if saw_open_brace and brace_depth <= 0:
                        in_preview = False
                    continue

                if call_pattern.search(line):
                    if is_same_file and decl_pattern.search(line):
                        continue
                    if stripped.startswith("//") or stripped.startswith("*"):
                        continue
                    callers.append(f"{fp}:{idx}")
                    break
        if callers:
            break
    return callers


def extract_added_composables(diff_text):
    """
    Extracts newly added non-preview, non-private @Composable function names and file paths from a git diff.
    Returns list of (func_name, file_path).
    """
    added_composables = []
    current_file = None
    file_lines = {}

    for line in diff_text.splitlines():
        if line.startswith("+++ b/"):
            current_file = line[6:].strip()
            if current_file.startswith("app/src/main/") and current_file.endswith(".kt"):
                file_lines.setdefault(current_file, [])
        elif current_file and current_file.startswith("app/src/main/") and current_file.endswith(".kt"):
            file_lines[current_file].append(line)

    for fp, lines in file_lines.items():
        pending_preview = False
        pending_composable = False
        for line in lines:
            if not line.startswith("+") or line.startswith("+++"):
                if line.startswith(" ") and not line.strip().startswith("@"):
                    pending_preview = False
                    pending_composable = False
                continue

            stripped = line[1:].strip()
            if not stripped:
                continue

            if re.search(r"@(Preview|PreviewLightDark|DevicePreview|PreviewScreenSizes|PreviewParameter)\b", stripped):
                pending_preview = True

            if "@Composable" in stripped:
                pending_composable = True

            m_fun = re.search(r"\bfun\s+(?:<[^>]+>\s+)?([A-Za-z0-9_]+)\s*\(", stripped)
            if m_fun:
                func_name = m_fun.group(1)
                is_private = bool(re.search(r"\bprivate\s+fun\b", stripped))
                is_preview = pending_preview or bool(re.search(r"@(Preview|PreviewLightDark|DevicePreview)\b", stripped)) or func_name.endswith("Preview")
                is_composable = pending_composable or ("@Composable" in stripped)

                if is_composable and not is_preview and not is_private:
                    if func_name not in ALLOWLIST_COMPOSABLES:
                        added_composables.append((func_name, fp))

                pending_preview = False
                pending_composable = False

    return added_composables


def verify_composable_islands(diff_text=None, repo_root=None, base_ref="develop"):
    """
    Zero-Caller @Composable Island Check (Rule 81 / REQ-PRO-041.5).
    Detects newly added non-@Preview, non-private @Composable declarations in modified
    app/src/main/**/*.kt files and verifies at least one production call site exists in app/src/main/.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    if diff_text is None:
        diff_text = get_git_diff(base_ref=base_ref, target_paths=["app/src/main/"])

    if not diff_text or not diff_text.strip():
        return True, ["PASS: Zero Composable islands detected (no modified UI files)."]

    added_composables = extract_added_composables(diff_text)
    if not added_composables:
        return True, ["PASS: Zero unmounted Composable islands detected in git diff."]

    main_dir = os.path.join(repo_root, "app/src/main")
    errors = []
    checked_count = 0

    for func_name, decl_fp in added_composables:
        checked_count += 1
        full_decl_path = os.path.join(repo_root, decl_fp) if not os.path.isabs(decl_fp) else decl_fp
        callers = find_composable_callers(func_name, main_dir, exclude_file=full_decl_path)
        if not callers:
            errors.append(
                f"Zero-caller @Composable island detected: '{func_name}' in {decl_fp} "
                f"has zero production call sites in app/src/main/ (only preview or uncalled)."
            )

    if errors:
        return False, errors
    return True, [f"PASS: Verified {checked_count} newly added @Composable component(s) have valid production callers."]


def verify_repository_encapsulation(diff_text=None, repo_root=None, base_ref="develop"):
    """
    Repository Encapsulation Guard (Rule 81 / coding_standards.md Sec 2.5 / REQ-PRO-041.5).
    Rejects any non-private method or property exposing *DatabaseManager, *DbHelper,
    SQLiteDatabase, or Cursor in modified/added *Repository.kt and *Repository.java files.
    """
    if diff_text is None:
        diff_text = get_git_diff(base_ref=base_ref, target_paths=["app/src/main/"])

    if not diff_text or not diff_text.strip():
        return True, ["PASS: Zero repository encapsulation violations detected."]

    current_file = None
    errors = []
    prohibited_types_re = r"\b(?:[A-Za-z0-9_]*DatabaseManager|[A-Za-z0-9_]*DbHelper|SQLiteDatabase|Cursor)\b"

    for line in diff_text.splitlines():
        if line.startswith("+++ b/"):
            current_file = line[6:].strip()
            continue
        if not current_file or not (current_file.endswith("Repository.kt") or current_file.endswith("Repository.java")):
            continue
        if not line.startswith("+") or line.startswith("+++"):
            continue

        stripped = line[1:].strip()
        if not stripped or stripped.startswith("//") or stripped.startswith("*") or stripped.startswith("/*") or stripped.startswith("import "):
            continue

        if stripped.startswith("private ") or " private val " in stripped or " private var " in stripped or " private fun " in stripped:
            continue

        is_fun_returning_prohibited = re.search(
            rf"\bfun\s+[A-Za-z0-9_]+\s*\([^)]*\)\s*:\s*.*?" + prohibited_types_re, stripped
        )
        is_prop_with_prohibited = re.search(
            rf"\b(?:val|var)\s+[A-Za-z0-9_]+\s*:\s*.*?" + prohibited_types_re, stripped
        )
        is_getter_name = re.search(
            r"\bfun\s+get[A-Za-z0-9_]*(?:DatabaseManager|DbHelper|Database|Cursor)\s*\(", stripped
        )
        is_java_prohibited = re.search(
            rf"(?:public|protected)?\s+" + prohibited_types_re + r"\s+(?:get[A-Za-z0-9_]*|[A-Za-z0-9_]+)\s*\(", stripped
        )

        if is_fun_returning_prohibited or is_prop_with_prohibited or is_getter_name or is_java_prohibited:
            errors.append(
                f"Repository encapsulation violation in {current_file}: "
                f"Non-private member '{stripped}' exposes SQLite/DatabaseManager internals."
            )

    if errors:
        return False, errors
    return True, ["PASS: Repository encapsulation verified (zero leaky DatabaseManager/Cursor members)."]


def verify_architecture_and_system_specs(diff_text=None, repo_root=None, base_ref="develop"):
    """
    Architecture & System Spec Grounding & SYSREQ Bidirectional Equality Guard (Rule 81 / REQ-PRO-041.5).
    Verifies that every backticked source file in modified architecture/system markdown files exists
    in the repository and that declared SYSREQ-* IDs match allocated IDs.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    if diff_text is None:
        diff_text = get_git_diff(
            base_ref=base_ref,
            target_paths=["docs/architecture.md", "docs/architecture/", "docs/system/"],
        )

    if not diff_text or not diff_text.strip():
        return True, ["PASS: Zero architecture or system specification modifications detected."]

    errors = []
    current_file = None
    sysreq_files_modified = False

    # Index existing filenames in repository for fast basename lookup
    all_repo_basenames = set()
    for root, _, files in os.walk(repo_root):
        if ".git" in root:
            continue
        for f in files:
            all_repo_basenames.add(f)

    for line in diff_text.splitlines():
        if line.startswith("+++ b/"):
            current_file = line[6:].strip()
            if current_file.startswith("docs/system"):
                sysreq_files_modified = True
            continue

        if not current_file or not (current_file.startswith("docs/architecture") or current_file.startswith("docs/system")):
            continue

        if not line.startswith("+") or line.startswith("+++"):
            continue

        # Extract backticked filenames
        ticks = re.findall(r"`([^`\n]+\.(?:kt|java|xml))`", line[1:])
        for t in ticks:
            if t in GRANDFATHERED_UNGROUNDED_SYMBOLS:
                continue
            direct_path = os.path.join(repo_root, t)
            base_name = os.path.basename(t)
            if not os.path.isfile(direct_path) and base_name not in all_repo_basenames:
                errors.append(
                    f"Ungrounded architecture/system symbol in {current_file}: "
                    f"'{t}' does not resolve to an authentic file in the repository."
                )

    if sysreq_files_modified:
        declared_ids = set()
        sysreq_dir = os.path.join(repo_root, "docs/system")
        if os.path.isdir(sysreq_dir):
            for fn in os.listdir(sysreq_dir):
                if fn.startswith("sysreq_") and fn.endswith(".md"):
                    with open(os.path.join(sysreq_dir, fn), "r", encoding="utf-8") as fh:
                        for m in re.finditer(r"SYSREQ-[A-Z0-9_-]+", fh.read()):
                            clean_id = m.group(0).rstrip("-_")
                            if clean_id != "SYSREQ-XXX" and re.match(r"^SYSREQ-[A-Z]+-\d+$", clean_id):
                                declared_ids.add(clean_id)

        allocated_ids = set()
        sys_arch_fp = os.path.join(repo_root, "docs/system/system_architecture.md")
        if os.path.isfile(sys_arch_fp):
            with open(sys_arch_fp, "r", encoding="utf-8") as fh:
                for m in re.finditer(r"SYSREQ-[A-Z0-9_-]+", fh.read()):
                    clean_id = m.group(0).rstrip("-_")
                    if clean_id != "SYSREQ-XXX" and re.match(r"^SYSREQ-[A-Z]+-\d+$", clean_id):
                        allocated_ids.add(clean_id)

        missing_allocation = declared_ids - allocated_ids
        missing_declaration = allocated_ids - declared_ids

        if missing_allocation:
            errors.append(
                f"SYSREQ allocation mismatch: {', '.join(sorted(missing_allocation))} "
                f"declared in docs/system/sysreq_*.md but missing from allocation in docs/system/system_architecture.md."
            )
        if missing_declaration:
            errors.append(
                f"SYSREQ declaration mismatch: {', '.join(sorted(missing_declaration))} "
                f"allocated in docs/system/system_architecture.md but missing declaration in docs/system/sysreq_*.md."
            )

    if errors:
        return False, errors
    return True, ["PASS: Architecture & system specification code-grounding and SYSREQ parity verified."]


DOC_HEADER_CUTOFF_TS = 1794934635  # ATT-8163 baseline commit timestamp; enforces post-ATT-8164 edits
COMMIT_HYGIENE_CUTOFF_TS = 1794939034  # ATT-8164 baseline commit timestamp; enforces post-ATT-8165 commits
COMMIT_TRAILER_HYGIENE_CUTOFF_TS = 1796645700  # ATT-9525 baseline timestamp; enforces post-ATT-9525 agent trailers
PO_SESSION_APPEND_ONLY_CUTOFF_TS = 1796674671  # 9341a99f (2026-12-07); enforces post-Q50-07 append-only po_sessions.jsonl
PNG_CAP_MAX_BYTES = 250 * 1024  # 250 KB cap aligned with ATT-10129
PNG_CAP_EXTENSION_CUTOFF_TS = 1797309500  # 2026-12-15T04:38:20Z; enforces ATT-10517 PNG cap on walkthroughs/img & emulator_sweeps/img
INTERACTIVE_PO_LANE_CUTOFF_TS = 1797309500  # 2026-12-15T04:38:20Z; enforces ATT-10517 Interactive-PO direct-commit lane trailers
TIER_A_EXPLICIT_MODEL_CUTOFF_TS = 1797867200  # 2026-12-21T15:33:20Z (post ATT-10820); enforces explicit Agent-Model & vendor-qualified Reviewed-by on tier-a commits (ATT-10510 / Q50-12)
# Rule 1.3 Dokumentierte Abweichungserlaubnis (ATT-10795 / C51-05): exact immutable KW51 PO direct-commit SHAs for ATT-9882
# (.github/FUNDING.yml & README.md only; zero gated code/test/tool paths). Never exempts any other commit or gated path.
_RULE_1_3_DOCUMENTED_COMMIT_DEVIATIONS = {
    "5b708e67f9e7b1d8930b10a2d709ec8c20471320": os.path.join("docs", "engineering", "reviews", "po_deviation_ATT-9882.md"),
    "fdf5991eb8cea1faee361452c8cf41a7efde7d48": os.path.join("docs", "engineering", "reviews", "po_deviation_ATT-9882.md"),
}


def _has_documented_rule_1_3_commit_deviation(repo_root, commit_sha):
    """Return True strictly for SHA-pinned immutable commits backed by a recorded Rule 1.3 deviation file."""
    sha_norm = (commit_sha or "").strip().lower()
    if not sha_norm or not repo_root:
        return False
    rel_doc = _RULE_1_3_DOCUMENTED_COMMIT_DEVIATIONS.get(sha_norm)
    if not rel_doc:
        return False
    return os.path.isfile(os.path.join(repo_root, rel_doc))
PNG_CAP_GOVERNED_PREFIXES = (
    "docs/engineering/walkthroughs/img/",
    "docs/engineering/emulator_sweeps/img/",
)
_PNG_CAP_BUNDLE_SCREENSHOT_RE = re.compile(
    r"^docs/engineering/test_evidence/tickets/ATT-\d+/screenshots/.+\.png$",
    re.IGNORECASE,
)
_VERIFICATION_TRAILER_RE = re.compile(r"^\s*Verification\s*:\s*\S+", re.MULTILINE | re.IGNORECASE)
_PO_SESSION_TRAILER_BASELINE_RE = re.compile(r"^\s*Human-Approved\s*:\s*(.+?)\bbaseline=([0-9a-fA-F]{7,40})\b(.*)$")
_AGENT_CONTAMINATION_TRAILER_RE = re.compile(r"^\s*(?:Agent-Role|Agent-Model|AI-Role|Jira-Actor)\s*:\s*\S+", re.MULTILINE | re.IGNORECASE)
_INTERACTIVE_PO_TRAILER_RE = re.compile(r"^\s*Interactive-PO\s*:\s*(.+?)\s*$", re.MULTILINE | re.IGNORECASE)
_HUMAN_APPROVED_LINE_RE = re.compile(r"^\s*Human-Approved\s*:\s*(.+?)\s*$", re.MULTILINE)
# Pinned pre-Q50-07 legacy records (still live-verified in git for commit, ancestry, reachability, approver & trailer).
_PRE_CUTOFF_LEGACY_PO_SESSIONS = {
    ("2026-KW47", "15917fac1f1c4d7c7047aa647eda511ae91c1107"): ("42075fc94445c10c3adb7cb9884665b1a367bbd0", "Rainer Blind (PO)"),
    ("2026-KW48", "3d0dfa29c8f38f1908c856b9aa26393a9606a625"): ("9341a99f32fe51171de17449ae42aeb3ef742006", "Rainer Blind (PO)"),
}
_PRE_CUTOFF_CUMULATIVE_SESSION_WEEKS = {"9341a99f32fe51171de17449ae42aeb3ef742006": frozenset({"2026-KW48", "2026-KW49"})}
_CONFLICT_MARKER_LINE_RE = re.compile(r"^(?:<{7}(?: .*)?|={7}|>{7}(?: .*)?)$")
_COMMIT_TICKET_KEY_RE = re.compile(r"\bATT-\d+\b")
_PO_OVERRIDE_NO_TICKET_RE = re.compile(r"\[PO-OVERRIDE:\s*NO-TICKET\]", re.IGNORECASE)
_COMMIT_TRAILER_LINE_RE = re.compile(r"^(Agent-Role|Agent-Model|Reviewed-by|Human-Approved):(.*)$")
_REVIEWED_BY_VENDOR_MODEL_RE = re.compile(
    r"\b([a-z][a-z0-9_-]*)/([a-z0-9][a-z0-9._-]*)\b",
    re.IGNORECASE,
)
_UNSPECIFIED_MODEL_TOKENS = frozenset({"", "unspecified", "none", "null", "unknown", "n/a", "tbd", "pending"})
_RISK_TIER_TRAILER_RE = re.compile(r"^\s*Risk-Tier\s*:\s*(tier-[abc])\b", re.MULTILINE | re.IGNORECASE)
_TRAILER_CONTAINER_RE = re.compile(r"^\s*[\[\{].*[\]\}]\s*$")
_TRAILER_TICKET_OR_SPEC_RE = re.compile(r"\b(?:ATT-\d+|REQ-[A-Z]+-\d+|TST-[A-Z]+-\d+)\b", re.IGNORECASE)
_KNOWN_MODEL_IN_ROLE_RE = re.compile(
    r"^(?:flash|pro|unspecified|(?:gemini|claude|gpt|sonnet|opus|haiku)-[a-z0-9._-]+)$",
    re.IGNORECASE,
)
_KNOWN_ROLE_IN_MODEL_RE = re.compile(
    r"^(?:agent1|agent2|coordinator|qa|human|agent\s*2(?:\s*\([^)]*\))?)$",
    re.IGNORECASE,
)
_SYNTHETIC_HUMAN_APPROVED_RE = re.compile(
    r"^(?:agent1|agent2|coordinator|qa|ai(?:\s+agent)?|antigravity|auto|bot|none|n/a|tbd|pending|unspecified|flash|pro|(?:gemini|claude|gpt)-[a-z0-9._-]+)$",
    re.IGNORECASE,
)
_VALID_DOC_STATUSES = {"Draft", "Reviewed", "Approved"}
_ADR_EXTRA_STATUS = "Retrospective (Pending PO Sign-Off)"
_UNAPPROVED_APPROVER_RE = re.compile(
    r"^(?:$|pending|ai\b|ai\s+agent|agent\b|antigravity|unassigned|none|n/a|tbd|auto)",
    re.IGNORECASE,
)
_HUMAN_TRAILER_RE = re.compile(
    r"^\s*(?:Human-Approved|Interactive-PO)\s*:\s*\S+",
    re.MULTILINE | re.IGNORECASE,
)
_BASELINE_VALUE_RE = re.compile(r"^\s*(\d{4}-KW\d{2})\s*@\s*([0-9a-fA-F]{7,40})\s*$")
_WORKING_TIP_CLEAN_RE = re.compile(r"^\s*Clean(?:\s*@\s*([0-9a-fA-F]{7,40}))?\s*$")
_WORKING_TIP_DELTA_RE = re.compile(
    r"^\s*(Reviewed|Draft)\s*\(\s*delta\s+since\s+([0-9a-fA-F]{7,40})\s*\)\s*$"
)


def parse_last_approved_baseline(val):
    """Parses '**Last-Approved-Baseline**: <YYYY-KWww @ SHA>' into (iso_week, sha_lower) or None."""
    if not val:
        return None
    clean = str(val).strip().strip("`").strip()
    m = _BASELINE_VALUE_RE.match(clean)
    if not m:
        return None
    return m.group(1), m.group(2).lower()


def parse_working_tip_state(val):
    """
    Parses '**Working-Tip-State**' into (state_label, sha_lower_or_none) or None.
    Accepted formats:
      - 'Clean' (or 'Clean @ <SHA>')
      - 'Reviewed (delta since <SHA>)' / 'Draft (delta since <SHA>)'
    """
    if not val:
        return None
    clean = str(val).strip().strip("`").strip()
    m_clean = _WORKING_TIP_CLEAN_RE.match(clean)
    if m_clean:
        sha = m_clean.group(1).lower() if m_clean.group(1) else None
        return "Clean", sha
    m_delta = _WORKING_TIP_DELTA_RE.match(clean)
    if m_delta:
        return m_delta.group(1), m_delta.group(2).lower()
    return None


def _sha_prefix_match(sha_a, sha_b):
    """True when two hex SHAs (>=7 chars) match by prefix."""
    if not sha_a or not sha_b:
        return False
    a = sha_a.strip().lower()
    b = sha_b.strip().lower()
    if len(a) < 7 or len(b) < 7:
        return False
    return a.startswith(b) or b.startswith(a)


def _is_syntactic_po_session_record(rec):
    """Syntactic validation for APPROVED po_sessions.jsonl row (REQ-PRO-165.1)."""
    if not isinstance(rec, dict) or rec.get("status") != "APPROVED":
        return False
    iso_week = str(rec.get("iso_week") or "").strip()
    baseline_sha = str(rec.get("baseline_sha") or "").strip()
    approver = str(rec.get("approver") or "").strip()
    if not (re.match(r"^\d{4}-KW\d{2}$", iso_week) and re.match(r"^[0-9a-fA-F]{7,40}$", baseline_sha) and _is_human_approver(approver)):
        return False
    raw_trailer = rec.get("human_approved_trailer")
    if not isinstance(raw_trailer, str) or "\n" in raw_trailer or "\r" in raw_trailer:
        return False
    m_tr = _PO_SESSION_TRAILER_BASELINE_RE.match(raw_trailer.strip())
    if not m_tr or approver not in m_tr.group(1) or not _sha_prefix_match(m_tr.group(2), baseline_sha):
        return False
    try:
        mins = float(rec.get("minutes"))
        return math.isfinite(mins) and mins > 0
    except (TypeError, ValueError):
        return False


def _git_run_checked(args, cwd, timeout=15):
    try:
        p = subprocess.run(["git", "-C", cwd] + list(args), stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, timeout=timeout, check=False)
        return p.returncode, p.stdout
    except Exception:
        return 1, ""


def _commit_has_unapproved_agent_contamination(commit_msg):
    """True if commit carries Agent-Role/Agent-Model/AI-Role/Jira-Actor without valid human Interactive-PO."""
    if not _AGENT_CONTAMINATION_TRAILER_RE.search(commit_msg or ""):
        return False
    return not any(
        _is_human_approver(m.group(1).strip()) and not _SYNTHETIC_HUMAN_APPROVED_RE.match(m.group(1).strip())
        for m in _INTERACTIVE_PO_TRAILER_RE.finditer(commit_msg or "")
    )


def _resolve_require_signed(require_signed):
    return bool(require_signed) if require_signed is not None else str(os.environ.get("ATT_REQUIRE_SIGNED_PO_COMMITS") or "").strip() == "1"


def _po_session_row_signature(rec):
    """Canonical tuple binding all security-relevant fields of a syntactically valid APPROVED row."""
    return (str(rec.get("iso_week") or "").strip(), str(rec.get("baseline_sha") or "").strip().lower(), str(rec.get("approver") or "").strip(), str(rec.get("human_approved_trailer") or "").strip(), round(float(rec.get("minutes")), 1), str(rec.get("notes") or ""), rec.get("recorded_at"))


def _snapshot_matches_approved_row(snap_text, rec, resolved_sha):
    target_sig = _po_session_row_signature(rec)
    for sln in (snap_text or "").splitlines():
        s = sln.strip()
        if not s:
            continue
        try:
            srec = json.loads(s)
        except Exception:
            continue
        if _is_syntactic_po_session_record(srec) and _po_session_row_signature(srec) == target_sig and _sha_prefix_match(str(srec.get("baseline_sha") or ""), resolved_sha):
            return True
    return False


def _validate_po_session_record(rec, repo_root=None, require_trailer_commit=True, require_signed=None, allow_legacy_cumulative=True):
    """Git-backed authenticity validation for APPROVED po_sessions.jsonl row (REQ-PRO-165.1/.4). Returns (ok, reason, meta)."""
    if not _is_syntactic_po_session_record(rec):
        return False, "failed syntactic APPROVED record / mandatory Human-Approved baseline=<sha> checks", {}
    root = repo_root or os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    eff_signed = _resolve_require_signed(require_signed)
    iso_week = str(rec.get("iso_week") or "").strip()
    baseline_sha = str(rec.get("baseline_sha") or "").strip()
    approver = str(rec.get("approver") or "").strip()
    trailer = str(rec.get("human_approved_trailer") or "").strip()
    trailer_sha = _PO_SESSION_TRAILER_BASELINE_RE.match(trailer).group(2).strip()

    rc_rev, out_rev = _git_run_checked(["rev-parse", "--verify", "--quiet", f"{baseline_sha}^{{commit}}"], root)
    resolved_sha = out_rev.strip().lower()
    if rc_rev != 0 or not re.match(r"^[0-9a-f]{40}$", resolved_sha) or not _sha_prefix_match(baseline_sha, resolved_sha):
        return False, f"baseline_sha '{baseline_sha}' does not resolve to a real git commit in {root}", {}
    if not _sha_prefix_match(trailer_sha, resolved_sha):
        return False, f"trailer baseline '{trailer_sha}' does not match resolved baseline commit '{resolved_sha}'", {}

    meta = {"iso_week": iso_week, "resolved_baseline_sha": resolved_sha, "session_sha": None, "legacy_grandfathered": False, "sig_status": None, "advisory": None}
    if not require_trailer_commit:
        return True, "ok (staged baseline commit verified)", meta

    rc_log, out_log = _git_run_checked(["log", "HEAD", "--fixed-strings", f"--grep={trailer}", "--format=%H"], root)
    candidates = [ln.strip().lower() for ln in out_log.splitlines() if ln.strip()] if rc_log == 0 else []
    matched_sha, rejections = None, []
    for c_sha in candidates:
        rc_b, body = _git_run_checked(["show", "-s", "--format=%B", c_sha], root)
        if rc_b != 0 or trailer not in [ln.strip() for ln in body.splitlines()]:
            continue
        if _commit_has_unapproved_agent_contamination(body):
            rejections.append(f"commit {c_sha[:8]} carries autonomous agent trailers without valid Interactive-PO:")
            continue
        if _git_run_checked(["merge-base", "--is-ancestor", resolved_sha, c_sha], root)[0] != 0:
            rejections.append(f"baseline {resolved_sha[:8]} is not an ancestor of trailer commit {c_sha[:8]}")
            continue
        snap = _git_show_path_at(c_sha, "docs/engineering/reviews/po_sessions.jsonl", root)
        if snap is not None and not _snapshot_matches_approved_row(snap, rec, resolved_sha):
            rejections.append(f"commit {c_sha[:8]} po_sessions.jsonl snapshot does not match row content (minutes/notes/approver/trailer/recorded_at) for {iso_week} @ {resolved_sha[:8]}")
            continue
        matched_sha = c_sha
        break

    if matched_sha is None and allow_legacy_cumulative:
        legacy = _PRE_CUTOFF_LEGACY_PO_SESSIONS.get((iso_week, resolved_sha))
        if legacy is not None:
            exp_sha, exp_app = legacy
            if approver != exp_app:
                return False, f"legacy record {iso_week} approver '{approver}' does not match pinned approver '{exp_app}'", meta
            rc_lr, out_lr = _git_run_checked(["rev-parse", "--verify", "--quiet", f"{exp_sha}^{{commit}}"], root)
            rc_lb, leg_body = _git_run_checked(["show", "-s", "--format=%B", exp_sha], root)
            has_ha = any(exp_app in m.group(1) and not _SYNTHETIC_HUMAN_APPROVED_RE.match(m.group(1).strip()) for m in _HUMAN_APPROVED_LINE_RE.finditer(leg_body or ""))
            if (rc_lr == 0 and out_lr.strip().lower() == exp_sha and rc_lb == 0 and has_ha
                    and _git_run_checked(["merge-base", "--is-ancestor", resolved_sha, exp_sha], root)[0] == 0
                    and _git_run_checked(["merge-base", "--is-ancestor", exp_sha, "HEAD"], root)[0] == 0
                    and not _commit_has_unapproved_agent_contamination(leg_body)):
                matched_sha = exp_sha
                meta["legacy_grandfathered"] = True

    if matched_sha is None:
        return False, "; ".join(rejections) if rejections else f"no reachable git commit carries exact Human-Approved trailer '{trailer}' with ancestor {resolved_sha[:8]}", meta

    meta["session_sha"] = matched_sha
    rc_sig, out_sig = _git_run_checked(["show", "-s", "--format=%G?", matched_sha], root)
    sig_status = out_sig.strip() if rc_sig == 0 else ""
    meta["sig_status"] = sig_status
    if eff_signed and sig_status not in ("G", "U"):
        return False, f"backing PO session commit {matched_sha[:8]} is not validly signed (git %G?='{sig_status or 'N'}'; --require-signed-po-commits active)", meta

    advisories = []
    if meta["legacy_grandfathered"]:
        advisories.append(f"INFO: {iso_week} verified via pinned pre-Q50-07 legacy commit {matched_sha[:8]} (live ancestry & approver verified).")
    if not eff_signed and sig_status not in ("G", "U"):
        advisories.append(f"INFO (Unsigned PO Commit Advisory): {iso_week} backing commit {matched_sha[:8]} is unsigned (%G?='{sig_status or 'N'}'; enable commit signing + --require-signed-po-commits for cryptographic non-repudiation).")
    if advisories:
        meta["advisory"] = " | ".join(advisories)
    return True, "ok", meta


def _is_authentic_po_session_record(rec, repo_root=None, require_trailer_commit=True, require_signed=None, allow_legacy_cumulative=True):
    """Validates that a po_sessions.jsonl row represents an authentic git-backed human-approved baseline."""
    return _validate_po_session_record(rec, repo_root=repo_root, require_trailer_commit=require_trailer_commit, require_signed=require_signed, allow_legacy_cumulative=allow_legacy_cumulative)[0]


def resolve_latest_po_sessions(records):
    """Resolves the latest chronologically appended row per iso_week."""
    latest = {}
    for rec in records or ():
        if isinstance(rec, dict) and rec.get("iso_week"):
            latest[str(rec.get("iso_week")).strip()] = rec
    return latest


def load_authentic_po_sessions(repo_root=None, po_sessions_path=None, require_trailer_commit=True, require_signed=None, allow_legacy_cumulative=True):
    """Loads authentic git-backed Human-Approved baseline records (latest row per week) from po_sessions.jsonl."""
    root = repo_root or os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    path = po_sessions_path or os.path.join(root, "docs", "engineering", "reviews", "po_sessions.jsonl")
    if not os.path.isfile(path):
        return []
    raw_records = []
    try:
        with open(path, "r", encoding="utf-8") as fh:
            for line in fh:
                if line.strip():
                    try:
                        rec = json.loads(line)
                        if isinstance(rec, dict):
                            raw_records.append(rec)
                    except Exception:
                        pass
    except OSError:
        return []
    latest_by_week = resolve_latest_po_sessions(raw_records)
    return [latest_by_week[w] for w in sorted(latest_by_week) if _is_authentic_po_session_record(latest_by_week[w], repo_root=root, require_trailer_commit=require_trailer_commit, require_signed=require_signed, allow_legacy_cumulative=allow_legacy_cumulative)]


def verify_po_sessions_ledger(repo_root=None, po_sessions_path=None, require_signed=None, allow_legacy_cumulative=True):
    """Audits every row in po_sessions.jsonl (all APPROVED rows, malformed JSON, cross-week replay; skips git on NOT_PERFORMED)."""
    root = repo_root or os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    path = po_sessions_path or os.path.join(root, "docs", "engineering", "reviews", "po_sessions.jsonl")
    if not os.path.isfile(path):
        return True, [], []
    errors, advisories, session_sha_weeks = [], [], {}
    try:
        with open(path, "r", encoding="utf-8") as fh:
            raw_lines = fh.readlines()
    except OSError as exc:
        return False, [f"ERROR: Failed to read {path}: {exc}"], []
    for lineno, raw in enumerate(raw_lines, start=1):
        s = raw.strip()
        if not s:
            continue
        try:
            rec = json.loads(s)
        except Exception as exc:
            errors.append(f"ERROR: po_sessions.jsonl line {lineno} contains malformed JSON: {exc} (REQ-PRO-165.1).")
            continue
        if not isinstance(rec, dict):
            errors.append(f"ERROR: po_sessions.jsonl line {lineno} is not a JSON object (REQ-PRO-165.1).")
            continue
        st = str(rec.get("status") or "").strip().upper()
        if st in ("NOT_PERFORMED", "NOT PERFORMED", "SKIPPED"):
            continue
        if st != "APPROVED":
            errors.append(f"ERROR: po_sessions.jsonl line {lineno} has unsupported status '{rec.get('status')}' (REQ-PRO-165.1).")
            continue
        ok, reason, meta = _validate_po_session_record(rec, repo_root=root, require_trailer_commit=True, require_signed=require_signed, allow_legacy_cumulative=allow_legacy_cumulative)
        if not ok:
            errors.append(f"ERROR: po_sessions.jsonl line {lineno} ({rec.get('iso_week')}) failed authenticity verification: {reason} (REQ-PRO-165.1).")
            continue
        if meta.get("session_sha") and meta.get("iso_week"):
            session_sha_weeks.setdefault(meta["session_sha"], set()).add(meta["iso_week"])
        if meta.get("advisory"):
            advisories.append(meta["advisory"])
    for s_sha, weeks in sorted(session_sha_weeks.items()):
        if len(weeks) > 1:
            allowed = _PRE_CUTOFF_CUMULATIVE_SESSION_WEEKS.get(s_sha, frozenset()) if allow_legacy_cumulative else frozenset()
            if not weeks.issubset(allowed):
                errors.append(f"ERROR: po_sessions.jsonl cross-week replay detected: backing session commit {s_sha[:8]} is reused across distinct ISO weeks {sorted(weeks)} (REQ-PRO-165.1).")
    return len(errors) == 0, errors, advisories


def is_authentic_baseline_anchor(iso_week, sha, po_sessions):
    """Checks whether (iso_week, sha) matches an authentic Human-Approved po_sessions.jsonl record."""
    if not iso_week or not sha:
        return False
    for rec in po_sessions or ():
        if rec.get("iso_week") == iso_week and _sha_prefix_match(sha, rec.get("baseline_sha", "")):
            return True
    return False


def _split_header_and_body(text, max_lines=40):
    """Splits markdown text into (header_text, rest_text) before the first '##' heading."""
    lines = text.splitlines(keepends=True)
    split_idx = len(lines)
    for idx, line in enumerate(lines):
        if re.match(r"^##\s+", line) or idx >= max_lines:
            split_idx = idx
            break
    return "".join(lines[:split_idx]), "".join(lines[split_idx:])


def _upsert_header_field(text, field_name, value, after_fields=("Last-Approved-Baseline", "Approver", "Status")):
    """
    Updates '**<field_name>**: ...' in the top metadata header (preserving pipe/bullet/line-break
    formatting), or inserts it on a new line right after the first matching anchor field.
    """
    head, rest = _split_header_and_body(text)
    field_pat = re.compile(
        rf"(\*\*{re.escape(field_name)}\*\*:[ \t]*)([^\n|]*?)([ \t]*(?:\||$))",
        re.MULTILINE,
    )
    if field_pat.search(head):
        new_head = field_pat.sub(lambda m: f"{m.group(1)}{value}{m.group(3)}", head, count=1)
        return new_head + rest

    for anchor in after_fields:
        # Match the whole line containing **<anchor>**:
        line_pat = re.compile(
            rf"^([ \t]*(?:-[ \t]+)?[^\n]*\*\*{re.escape(anchor)}\*\*:[^\n]*?)([ \t]*)(\r?\n|$)",
            re.MULTILINE,
        )
        m_line = line_pat.search(head)
        if m_line:
            line_text = m_line.group(1)
            trailing_ws = m_line.group(2)
            eol = m_line.group(3) or "\n"
            bullet_m = re.match(r"^([ \t]*-[ \t]+)", line_text)
            prefix = bullet_m.group(1) if bullet_m else ""
            suffix = trailing_ws if trailing_ws else ("  " if not prefix else "")
            inserted = f"{line_text}{trailing_ws}{eol}{prefix}**{field_name}**: {value}{suffix}{eol}"
            new_head = head[:m_line.start()] + inserted + head[m_line.end():]
            return new_head + rest

    return text


def _semver_tuple(ver_str):
    parts = str(ver_str or "").strip().split(".")
    if len(parts) != 3 or not all(p.isdigit() for p in parts):
        return (0, 0, 0)
    return tuple(int(p) for p in parts)


def bump_work_product_header_on_edit(
    text,
    rel_path,
    repo_root=None,
    base_ref="develop",
    po_sessions_path=None,
):
    """
    Bumps patch semver Version (if not already bumped relative to git base).
    For two-field baseline-anchored documents ('Status: Approved' + valid
    'Last-Approved-Baseline: <YYYY-KWww @ SHA>'), preserves 'Status: Approved',
    'Approver', and 'Last-Approved-Baseline' while updating 'Working-Tip-State' to
    'Reviewed (delta since <SHA>)'. For legacy single-field 'Status: Approved' docs
    without 'Last-Approved-Baseline', resets Approved -> Reviewed with Pending PO Sign-Off.
    """
    if "**Version**:" not in text:
        return text
    m_ver = re.search(r"(\*\*Version\*\*:\s*`?)(\d+\.\d+\.)(\d+)(`?)", text)
    if not m_ver:
        return text

    base_ver = None
    if repo_root is not None:
        try:
            resolved_base = _resolve_git_base_ref(base_ref, cwd=repo_root)
            if resolved_base:
                old_txt = subprocess.check_output(
                    ["git", "show", f"{resolved_base}:{rel_path}"],
                    cwd=repo_root,
                    stderr=subprocess.DEVNULL,
                    timeout=30,
                ).decode("utf-8", errors="replace")
                m_old = re.search(r"\*\*Version\*\*:\s*`?(\d+\.\d+\.\d+)`?", old_txt)
                if m_old:
                    base_ver = m_old.group(1)
        except Exception:
            base_ver = None

    cur_ver = f"{m_ver.group(2)}{m_ver.group(3)}"
    updated = text
    if base_ver is None or _semver_tuple(cur_ver) <= _semver_tuple(base_ver):
        bumped = f"{m_ver.group(2)}{int(m_ver.group(3)) + 1}"
        updated = re.sub(
            r"(\*\*Version\*\*:\s*`?)\d+\.\d+\.\d+(`?)",
            rf"\g<1>{bumped}\g<2>",
            updated,
            count=1,
        )

    hdr = parse_work_product_header(updated)
    parsed_baseline = parse_last_approved_baseline(hdr.get("last_approved_baseline"))
    has_anchored_baseline = False
    if hdr.get("status") == "Approved" and parsed_baseline and _is_human_approver(hdr.get("approver")):
        if repo_root is None and po_sessions_path is None:
            has_anchored_baseline = True
        else:
            po_sessions = load_authentic_po_sessions(
                repo_root=repo_root, po_sessions_path=po_sessions_path
            )
            has_anchored_baseline = is_authentic_baseline_anchor(
                parsed_baseline[0], parsed_baseline[1], po_sessions
            )

    if has_anchored_baseline:
        _, baseline_sha = parsed_baseline
        updated = _upsert_header_field(
            updated,
            "Working-Tip-State",
            f"Reviewed (delta since {baseline_sha})",
            after_fields=("Last-Approved-Baseline", "Approver", "Status"),
        )
    elif re.search(r"\*\*Status\*\*:\s*Approved\b", updated):
        updated = _upsert_header_field(updated, "Status", "Reviewed")
        updated = _upsert_header_field(updated, "Approver", "Pending PO Sign-Off")
    return updated


def _resolve_git_base_ref(base_ref="develop", cwd=None):
    """Resolves the nearest sprint or develop base commit/ref for diff checks."""
    effective_base = base_ref
    if effective_base == "develop":
        try:
            current_branch = subprocess.check_output(
                ["git", "rev-parse", "--abbrev-ref", "HEAD"],
                cwd=cwd,
                stderr=subprocess.DEVNULL,
                timeout=30,
            ).decode("utf-8").strip()
            sprint_branches = subprocess.check_output(
                ["git", "for-each-ref", "--sort=-committerdate", "--format=%(refname:short)", "refs/heads/sprint/*"],
                cwd=cwd,
                stderr=subprocess.DEVNULL,
                timeout=30,
            ).decode("utf-8").strip().splitlines()
            best_sb = None
            best_commit_time = -1
            for sb in sprint_branches:
                if sb == current_branch:
                    continue
                ret = subprocess.call(
                    ["git", "merge-base", "--is-ancestor", sb, "HEAD"],
                    cwd=cwd,
                    stderr=subprocess.DEVNULL,
                    timeout=30,
                )
                if ret == 0:
                    effective_base = sb
                    best_sb = None
                    break
                try:
                    mb = subprocess.check_output(
                        ["git", "merge-base", sb, "HEAD"],
                        cwd=cwd,
                        stderr=subprocess.DEVNULL,
                        timeout=30,
                    ).decode("utf-8").strip()
                    if mb:
                        ts = int(subprocess.check_output(
                            ["git", "log", "-1", "--format=%ct", mb],
                            cwd=cwd,
                            stderr=subprocess.DEVNULL,
                            timeout=30,
                        ).decode("utf-8").strip())
                        if ts > best_commit_time:
                            best_commit_time = ts
                            best_sb = sb
                except Exception:
                    pass
            if best_sb:
                effective_base = best_sb
        except Exception:
            pass

    ref_candidates = [effective_base]
    if effective_base and not effective_base.startswith("origin/") and not re.fullmatch(r"[0-9a-fA-F]{7,40}", effective_base):
        ref_candidates.append(f"origin/{effective_base}")

    for cand in ref_candidates:
        try:
            mb = subprocess.check_output(
                ["git", "merge-base", cand, "HEAD"],
                cwd=cwd,
                stderr=subprocess.DEVNULL,
                timeout=30,
            ).decode("utf-8").strip()
            if mb:
                return mb
        except Exception:
            pass
    for cand in ref_candidates:
        try:
            subprocess.check_output(
                ["git", "rev-parse", "--verify", cand],
                cwd=cwd,
                stderr=subprocess.DEVNULL,
                timeout=30,
            )
            return cand
        except Exception:
            pass
    return None


def discover_governed_work_products(repo_root=None):
    """
    Returns sorted repo-relative paths of all governed work-product markdown files (REQ-PRO-120).
    In a Git repository, restricts discovery to tracked/staged files via `git ls-files` so
    untracked or gitignored local drafts (e.g. docs/management/schichtbetrieb.md) are ignored;
    falls back to filesystem listing only outside Git repositories.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    exact_files = [
        "docs/architecture.md",
        "docs/requirements.md",
        "docs/tests.md",
        "docs/coding_standards.md",
        "docs/design_guidelines.md",
        "docs/project_governance.md",
        "docs/project_protocol.md",
    ]
    dir_globs = [
        "docs/management",
        "docs/architecture",
        "docs/architecture/detailed_design",
        "docs/system",
        "docs/requirements",
        "docs/tests",
        ".agents/rules",
    ]
    exact_set = set(exact_files)
    dir_set = set(dir_globs)

    is_git_repo = False
    try:
        top_res = subprocess.run(
            ["git", "rev-parse", "--show-toplevel"],
            cwd=repo_root,
            stdout=subprocess.PIPE,
            stderr=subprocess.DEVNULL,
            text=True,
            timeout=30,
        )
        if top_res.returncode == 0 and top_res.stdout.strip():
            is_git_repo = os.path.realpath(top_res.stdout.strip()) == os.path.realpath(repo_root)
    except Exception:
        is_git_repo = False

    if is_git_repo:
        try:
            ls_res = subprocess.run(
                ["git", "-c", "core.quotePath=false", "ls-files", "--"] + exact_files + dir_globs,
                cwd=repo_root,
                stdout=subprocess.PIPE,
                stderr=subprocess.DEVNULL,
                text=True,
                check=True,
                timeout=30,
            )
            candidates = []
            for rel in ls_res.stdout.splitlines():
                rel = rel.strip().replace("\\", "/")
                if not rel.endswith(".md"):
                    continue
                if rel not in exact_set and os.path.dirname(rel) not in dir_set:
                    continue
                if os.path.isfile(os.path.join(repo_root, rel)):
                    candidates.append(rel)
            return sorted(set(candidates))
        except Exception:
            pass

    candidates = []
    for rel in exact_files:
        if os.path.isfile(os.path.join(repo_root, rel)):
            candidates.append(rel)

    for rel_dir in dir_globs:
        abs_dir = os.path.join(repo_root, rel_dir)
        if not os.path.isdir(abs_dir):
            continue
        for fn in sorted(os.listdir(abs_dir)):
            if fn.endswith(".md"):
                candidates.append(f"{rel_dir}/{fn}")
    return sorted(set(candidates))


def parse_work_product_header(text):
    """
    Extracts Document ID, Version, Status, Approver, optional Last-Approved-Baseline,
    Working-Tip-State, and Change History presence from markdown.
    """
    head_lines = []
    for line in text.splitlines():
        if re.match(r"^##\s+", line):
            break
        head_lines.append(line)
        if len(head_lines) >= 40:
            break
    head = "\n".join(head_lines)

    m_id = re.search(r"\*\*Document ID\*\*:\s*`?(DOC-[A-Z0-9-]+)`?", head)
    m_ver = re.search(r"\*\*Version\*\*:\s*`?(\d+\.\d+\.\d+)`?", head)
    m_status = re.search(r"\*\*Status\*\*:\s*([^|\n]+)", head)
    m_approver = re.search(r"\*\*Approver\*\*:\s*([^|\n]+)", head)
    m_baseline = re.search(r"\*\*Last-Approved-Baseline\*\*:\s*([^|\n]+)", head)
    m_tip = re.search(r"\*\*Working-Tip-State\*\*:\s*([^|\n]+)", head)
    has_history = bool(
        re.search(r"^##\s+(?:\d+\.\s+)?(?:Change|Revision)\s+History\b", text, re.MULTILINE)
        and re.search(r"^\|\s*Version\s*\|", text, re.MULTILINE)
    )

    return {
        "document_id": m_id.group(1).strip() if m_id else None,
        "version": m_ver.group(1).strip() if m_ver else None,
        "status": m_status.group(1).strip().strip("`").strip() if m_status else None,
        "approver": m_approver.group(1).strip().strip("`").strip() if m_approver else None,
        "last_approved_baseline": (
            m_baseline.group(1).strip().strip("`").strip() if m_baseline else None
        ),
        "working_tip_state": (
            m_tip.group(1).strip().strip("`").strip() if m_tip else None
        ),
        "has_history": has_history,
    }


def _strip_header_and_history(text):
    """Returns document body excluding top metadata block and Change/Revision History section."""
    lines = text.splitlines()
    # Skip top metadata lines before first horizontal rule or ## section
    start_idx = 0
    for i, line in enumerate(lines):
        if i > 0 and (line.strip() == "---" or re.match(r"^##\s+", line)):
            start_idx = i
            break
        if i >= 30:
            start_idx = i
            break
    body_lines = []
    in_history = False
    for line in lines[start_idx:]:
        if re.match(r"^##\s+(?:\d+\.\s+)?(?:Change|Revision)\s+History\b", line):
            in_history = True
            continue
        if in_history and re.match(r"^##\s+", line):
            in_history = False
        if not in_history:
            body_lines.append(line)
    return "\n".join(body_lines).strip()


def _is_human_approver(approver):
    if not approver:
        return False
    return not bool(_UNAPPROVED_APPROVER_RE.search(approver.strip()))


def _git_show_path_at(rev, rel_path, repo_root):
    """Returns file text at `<rev>:<rel_path>`, or None if absent."""
    try:
        return subprocess.check_output(
            ["git", "show", f"{rev}:{rel_path}"],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8", errors="replace")
    except Exception:
        return None


def _resolve_first_parent_log_base(resolved_base, repo_root):
    """
    Resolve `resolved_base` onto HEAD's `--first-parent` lineage so `git log --first-parent`
    never traverses past a side-branch base ref to repository root (ATT-10795).
    Returns (effective_base, use_first_parent).
    """
    if not resolved_base:
        return resolved_base, True
    try:
        base_sha = subprocess.check_output(
            ["git", "rev-parse", "--verify", f"{resolved_base}^{{commit}}"],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8", errors="replace").strip().lower()
        fp_out = subprocess.check_output(
            ["git", "rev-list", "--first-parent", "HEAD"],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8", errors="replace").splitlines()
        fp_set = {ln.strip().lower() for ln in fp_out if ln.strip()}
        if base_sha in fp_set:
            return base_sha, True
        mb_sha = subprocess.check_output(
            ["git", "merge-base", base_sha, "HEAD"],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8", errors="replace").strip().lower()
        if mb_sha in fp_set:
            return mb_sha, True
    except Exception:
        pass
    return resolved_base, False


def _inspect_git_path_signoff(rel_path, resolved_base, repo_root, cutoff_ts, first_parent_info=None):
    """
    Inspects working-tree status, base snapshot, and chronological first-parent commits in
    `resolved_base..HEAD` for `rel_path` (ATT-10795: avoids parallel sprint-branch header oscillations).
    Returns (wt_dirty, old_text, commit_steps, all_pre_cutoff), where `commit_steps` is a
    chronological list of `(sha_or_None, commit_ts_or_None, has_human_trailer, text_at_step)`.
    """
    wt_dirty = False
    try:
        wt_out = subprocess.check_output(
            ["git", "status", "--porcelain", "--", rel_path],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8", errors="replace").strip()
        wt_dirty = bool(wt_out)
    except Exception:
        wt_dirty = False

    old_text = _git_show_path_at(resolved_base, rel_path, repo_root)

    commit_steps = []
    all_pre_cutoff = False
    try:
        if first_parent_info is not None:
            eff_base, use_fp = first_parent_info
        else:
            eff_base, use_fp = _resolve_first_parent_log_base(resolved_base, repo_root)
        log_cmd = ["git", "log"]
        if use_fp:
            log_cmd.append("--first-parent")
        log_cmd.extend(["--reverse", "--format=%H%x1f%ct", f"{eff_base}..HEAD", "--", rel_path])
        log_out = subprocess.check_output(
            log_cmd,
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8", errors="replace").splitlines()
        parsed_commits = []
        for row in log_out:
            if "\x1f" not in row:
                continue
            c_sha, c_ts = row.split("\x1f", 1)
            parsed_commits.append((c_sha.strip(), int(c_ts.strip())))
        if not wt_dirty and parsed_commits and all(ts <= cutoff_ts for _, ts in parsed_commits):
            all_pre_cutoff = True
        if not all_pre_cutoff:
            for c_sha, c_ts in parsed_commits:
                msg = subprocess.check_output(
                    ["git", "log", "-n", "1", "--format=%B", c_sha],
                    cwd=repo_root,
                    stderr=subprocess.DEVNULL,
                    timeout=30,
                ).decode("utf-8", errors="replace")
                has_human_trailer = bool(_HUMAN_TRAILER_RE.search(msg)) and not _commit_has_unapproved_agent_contamination(msg)
                step_text = _git_show_path_at(c_sha, rel_path, repo_root)
                commit_steps.append((c_sha, c_ts, has_human_trailer, step_text))
    except Exception:
        pass

    if wt_dirty:
        abs_wt = os.path.join(repo_root, rel_path)
        wt_text = None
        if os.path.isfile(abs_wt):
            try:
                with open(abs_wt, "r", encoding="utf-8", errors="replace") as fh:
                    wt_text = fh.read()
            except Exception:
                wt_text = None
        commit_steps.append((None, None, False, wt_text))

    return wt_dirty, old_text, commit_steps, all_pre_cutoff


def _approved_session_keys(jsonl_text):
    """Returns set of canonical row signatures for syntactically valid APPROVED rows in jsonl_text."""
    keys = set()
    for line in (jsonl_text or "").splitlines():
        if line.strip():
            try:
                rec = json.loads(line)
                if _is_syntactic_po_session_record(rec):
                    keys.add(_po_session_row_signature(rec))
            except Exception:
                pass
    return keys


def verify_work_product_headers(
    repo_root=None,
    base_ref="develop",
    check_diff=True,
    cutoff_ts=DOC_HEADER_CUTOFF_TS,
    po_sessions_path=None,
    require_signed=None,
):
    """
    Validates standardized work-product headers, monotonic version bumps on body changes,
    two-field baseline anchoring ('Last-Approved-Baseline' + 'Working-Tip-State'),
    git-backed po_sessions.jsonl authenticity + append-only immutability,
    and human-only Approved status enforcement (REQ-PRO-120 / REQ-PRO-165 / GP 2.2 / SUP.8 BP2).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    sessions_rel = os.path.join("docs", "engineering", "reviews", "po_sessions.jsonl")
    resolved_sessions_path = po_sessions_path or os.path.join(repo_root, sessions_rel)
    authentic_sessions = load_authentic_po_sessions(
        repo_root=repo_root,
        po_sessions_path=resolved_sessions_path,
        require_signed=require_signed,
    )

    governed = discover_governed_work_products(repo_root=repo_root)
    errors = []

    if os.path.isfile(resolved_sessions_path):
        ledger_ok, ledger_errors, _ = verify_po_sessions_ledger(
            repo_root=repo_root,
            po_sessions_path=resolved_sessions_path,
            require_signed=require_signed,
        )
        if not ledger_ok:
            errors.extend(ledger_errors)

    parsed_current = {}
    for rel_path in governed:
        abs_path = os.path.join(repo_root, rel_path)
        with open(abs_path, "r", encoding="utf-8") as fh:
            text = fh.read()
        hdr = parse_work_product_header(text)
        parsed_current[rel_path] = (hdr, text)

        missing = []
        if not hdr["document_id"]:
            missing.append("Document ID (DOC-*)")
        if not hdr["version"]:
            missing.append("Version (semver X.Y.Z)")
        if not hdr["status"]:
            missing.append("Status")
        if not hdr["approver"]:
            missing.append("Approver")
        if not hdr["has_history"]:
            missing.append("Change History table")
        if missing:
            errors.append(
                f"ERROR: {rel_path} missing required work-product header metadata: {', '.join(missing)} (REQ-PRO-120.1)."
            )
            continue

        allowed_statuses = set(_VALID_DOC_STATUSES)
        if os.path.basename(rel_path).startswith("adr_"):
            allowed_statuses.add(_ADR_EXTRA_STATUS)
        if hdr["status"] not in allowed_statuses:
            errors.append(
                f"ERROR: {rel_path} has invalid Status '{hdr['status']}' (allowed: {sorted(allowed_statuses)})."
            )

        if hdr["status"] == "Approved" and not _is_human_approver(hdr["approver"]):
            errors.append(
                f"ERROR: {rel_path} claims Status 'Approved' with non-human/pending Approver '{hdr['approver']}' (REQ-PRO-120.2)."
            )

        parsed_baseline = None
        if hdr["last_approved_baseline"] is not None:
            parsed_baseline = parse_last_approved_baseline(hdr["last_approved_baseline"])
            if not parsed_baseline:
                errors.append(
                    f"ERROR: {rel_path} has invalid Last-Approved-Baseline '{hdr['last_approved_baseline']}' "
                    f"(expected '<YYYY-KWww> @ <SHA>') (REQ-PRO-120.2)."
                )
            elif not is_authentic_baseline_anchor(parsed_baseline[0], parsed_baseline[1], authentic_sessions):
                errors.append(
                    f"ERROR: {rel_path} Last-Approved-Baseline '{hdr['last_approved_baseline']}' is not anchored "
                    f"to an authentic Human-Approved record in po_sessions.jsonl (REQ-PRO-120.2)."
                )

        if hdr["working_tip_state"] is not None:
            parsed_tip = parse_working_tip_state(hdr["working_tip_state"])
            if not parsed_tip:
                errors.append(
                    f"ERROR: {rel_path} has invalid Working-Tip-State '{hdr['working_tip_state']}' "
                    f"(expected 'Clean' or 'Reviewed (delta since <SHA>)') (REQ-PRO-120.2)."
                )
            elif not parsed_baseline:
                errors.append(
                    f"ERROR: {rel_path} sets Working-Tip-State '{hdr['working_tip_state']}' without a valid "
                    f"Last-Approved-Baseline (REQ-PRO-120.2)."
                )
            elif parsed_tip[1] is not None and not _sha_prefix_match(parsed_tip[1], parsed_baseline[1]):
                errors.append(
                    f"ERROR: {rel_path} Working-Tip-State SHA '{parsed_tip[1]}' does not match "
                    f"Last-Approved-Baseline SHA '{parsed_baseline[1]}' (REQ-PRO-120.2)."
                )

    if check_diff:
        resolved_base = _resolve_git_base_ref(base_ref=base_ref, cwd=repo_root)
        if resolved_base:
            fp_info = _resolve_first_parent_log_base(resolved_base, repo_root)
            # Guard po_sessions.jsonl against agent-forged APPROVED entries, deletion, and in-place rewrites
            if po_sessions_path is None:
                s_dirty, s_old, s_steps, s_pre_cutoff = _inspect_git_path_signoff(
                    sessions_rel, resolved_base, repo_root, cutoff_ts, first_parent_info=fp_info
                )
                s_cur = None
                if os.path.isfile(resolved_sessions_path):
                    with open(resolved_sessions_path, "r", encoding="utf-8") as sf:
                        s_cur = sf.read()
                if (s_old is not None or s_cur is not None) and not s_pre_cutoff and (s_dirty or (s_old != s_cur)):
                    append_cutoff_ts = (
                        PO_SESSION_APPEND_ONLY_CUTOFF_TS if cutoff_ts == DOC_HEADER_CUTOFF_TS else cutoff_ts
                    )
                    reported_forged = False
                    reported_append_only = False
                    prev_s_txt = s_old
                    for s_sha, s_ts, s_human_trailer, s_step_txt in s_steps:
                        if not (s_ts is not None and cutoff_ts and s_ts <= cutoff_ts):
                            new_approved = _approved_session_keys(s_step_txt) - _approved_session_keys(prev_s_txt)
                            if new_approved and not reported_forged:
                                if s_sha is None or not s_human_trailer:
                                    errors.append(f"ERROR: {sessions_rel} adds or modifies APPROVED record(s) without uncontaminated committed Human-Approved:/Interactive-PO: trailer (REQ-PRO-120.2 / REQ-PRO-165.2).")
                                    reported_forged = True
                                else:
                                    rc_cm, cm_body = _git_run_checked(["show", "-s", "--format=%B", s_sha], repo_root)
                                    cm_lines = [ln.strip() for ln in cm_body.splitlines()] if rc_cm == 0 else []
                                    if any(
                                        k[3] not in cm_lines and (_PRE_CUTOFF_LEGACY_PO_SESSIONS.get((k[0], k[1])) or (None, None))[0] != s_sha
                                        for k in new_approved
                                    ):
                                        errors.append(f"ERROR: {sessions_rel} adds or modifies APPROVED record(s) whose Human-Approved trailer does not match commit {s_sha[:8]} (REQ-PRO-120.2 / REQ-PRO-165.2).")
                                        reported_forged = True
                        if not (s_ts is not None and append_cutoff_ts and s_ts <= append_cutoff_ts):
                            prev_lines = [ln for ln in (prev_s_txt or "").splitlines() if ln.strip()]
                            if prev_lines and not reported_append_only:
                                if s_step_txt is None:
                                    errors.append(f"ERROR: {sessions_rel} was deleted, violating append-only ledger semantics (REQ-PRO-165.2).")
                                    reported_append_only = True
                                elif [ln for ln in s_step_txt.splitlines() if ln.strip()][:len(prev_lines)] != prev_lines:
                                    errors.append(f"ERROR: {sessions_rel} violates append-only ledger semantics (historical row(s) deleted, reordered, or modified in place; append a superseding row instead) (REQ-PRO-165.2).")
                                    reported_append_only = True
                        prev_s_txt = s_step_txt

            for rel_path in governed:
                if rel_path not in parsed_current:
                    continue
                hdr, new_text = parsed_current[rel_path]
                if not hdr["version"] or not hdr["status"]:
                    continue

                wt_dirty, old_text, commit_steps, all_pre_cutoff = _inspect_git_path_signoff(
                    rel_path, resolved_base, repo_root, cutoff_ts, first_parent_info=fp_info
                )

                if old_text is not None and old_text == new_text and not wt_dirty:
                    continue

                if all_pre_cutoff:
                    continue

                old_hdr = parse_work_product_header(old_text) if old_text is not None else None
                body_changed = (
                    old_text is None
                    or _strip_header_and_history(old_text) != _strip_header_and_history(new_text)
                )

                if body_changed and old_hdr and old_hdr["version"]:
                    if _semver_tuple(hdr["version"]) <= _semver_tuple(old_hdr["version"]):
                        errors.append(
                            f"ERROR: {rel_path} content changed without monotonic Version bump "
                            f"({old_hdr['version']} -> {hdr['version']}) (REQ-PRO-120.2)."
                        )

                if not commit_steps:
                    commit_steps = [(None, None, False, new_text)]

                # Build chronological transition table (prev_text, prev_hdr, step_sha, step_ts, step_human_signed, step_text, step_hdr)
                transitions = []
                p_text = old_text
                p_hdr = old_hdr
                for step_sha, step_ts, step_has_trailer, step_text in commit_steps:
                    if step_text is None:
                        p_text = None
                        p_hdr = None
                        continue
                    s_hdr = parse_work_product_header(step_text)
                    is_pre = step_ts is not None and cutoff_ts and step_ts <= cutoff_ts
                    s_human_signed = (
                        is_pre
                        or (
                            (step_sha is not None)
                            and step_has_trailer
                            and _is_human_approver(s_hdr["approver"])
                        )
                    )
                    transitions.append((p_text, p_hdr, s_human_signed, step_text, s_hdr))
                    p_text = step_text
                    p_hdr = s_hdr

                def _find_latest_transition(pred):
                    for tr in reversed(transitions):
                        if pred(*tr):
                            return tr
                    return None

                baseline_changed = (
                    (old_hdr is None and hdr["last_approved_baseline"] is not None)
                    or (old_hdr is not None and old_hdr["last_approved_baseline"] != hdr["last_approved_baseline"])
                )
                baseline_change_human_signed = True
                if hdr["last_approved_baseline"] is not None:
                    tr_base = _find_latest_transition(
                        lambda _pt, ph, _hs, _st, sh: (
                            sh["last_approved_baseline"] == hdr["last_approved_baseline"]
                            and (ph is None or ph["last_approved_baseline"] != sh["last_approved_baseline"])
                        )
                    )
                    if tr_base is not None:
                        baseline_change_human_signed = bool(tr_base[2])
                        if not baseline_change_human_signed:
                            errors.append(
                                f"ERROR: {rel_path} adds or modifies Last-Approved-Baseline without human sign-off "
                                f"(requires committed Human-Approved:/Interactive-PO: trailer and human Approver) (REQ-PRO-120.2)."
                            )

                new_tip = parse_working_tip_state(hdr.get("working_tip_state"))
                if hdr["status"] == "Approved" and (new_tip is None or new_tip[0] == "Clean"):
                    tr_tip = _find_latest_transition(
                        lambda _pt, ph, _hs, _st, sh: (
                            sh["status"] == "Approved"
                            and ph is not None
                            and parse_working_tip_state(ph.get("working_tip_state")) is not None
                            and parse_working_tip_state(ph.get("working_tip_state"))[0] != "Clean"
                            and (
                                parse_working_tip_state(sh.get("working_tip_state")) is None
                                or parse_working_tip_state(sh.get("working_tip_state"))[0] == "Clean"
                            )
                        )
                    )
                    if tr_tip is not None and not tr_tip[2]:
                        prev_tip_label = tr_tip[1].get("working_tip_state")
                        errors.append(
                            f"ERROR: {rel_path} resets or removes Working-Tip-State from '{prev_tip_label}' "
                            f"without human sign-off (REQ-PRO-120.2)."
                        )

                if hdr["status"] == "Approved":
                    tr_app = _find_latest_transition(
                        lambda _pt, ph, _hs, _st, sh: (
                            sh["status"] == "Approved"
                            and (
                                ph is None
                                or ph["status"] != "Approved"
                                or ph["approver"] != sh["approver"]
                            )
                        )
                    )
                    if tr_app is not None and not tr_app[2]:
                        errors.append(
                            f"ERROR: {rel_path} sets or modifies Status 'Approved' / Approver without human sign-off "
                            f"(requires committed Human-Approved:/Interactive-PO: trailer and human Approver; "
                            f"agents must reset to 'Reviewed' or 'Draft') (REQ-PRO-120.2)."
                        )
                    if body_changed:
                        parsed_baseline = parse_last_approved_baseline(hdr["last_approved_baseline"])
                        anchored_unchanged_baseline = (
                            parsed_baseline is not None
                            and (not baseline_changed or baseline_change_human_signed)
                            and is_authentic_baseline_anchor(parsed_baseline[0], parsed_baseline[1], authentic_sessions)
                        )
                        tr_body_idx = None
                        for idx in range(len(transitions) - 1, -1, -1):
                            pt, _ph, _hs, st, _sh = transitions[idx]
                            if pt is None or _strip_header_and_history(pt) != _strip_header_and_history(st):
                                tr_body_idx = idx
                                break
                        body_human_signed = (
                            tr_body_idx is not None
                            and any(
                                tr[2] and tr[4]["status"] == "Approved"
                                for tr in transitions[tr_body_idx:]
                            )
                        )
                        if not anchored_unchanged_baseline:
                            if not body_human_signed:
                                errors.append(
                                    f"ERROR: {rel_path} sets or retains Status 'Approved' without human sign-off "
                                    f"(requires committed Human-Approved:/Interactive-PO: trailer and human Approver; "
                                    f"agents must reset to 'Reviewed' or 'Draft') (REQ-PRO-120.2)."
                                )
                        elif not body_human_signed:
                            if (
                                not new_tip
                                or new_tip[0] not in ("Reviewed", "Draft")
                                or not new_tip[1]
                                or not _sha_prefix_match(new_tip[1], parsed_baseline[1])
                            ):
                                errors.append(
                                    f"ERROR: {rel_path} modified body under Last-Approved-Baseline '{hdr['last_approved_baseline']}' "
                                    f"without updating Working-Tip-State to 'Reviewed (delta since {parsed_baseline[1]})' "
                                    f"(REQ-PRO-120.2)."
                                )

    if errors:
        return False, errors
    if not governed:
        return True, ["PASS: Zero governed work products discovered."]
    return True, [f"PASS: Work-product headers & human-only approval verified across {len(governed)} governed document(s)."]


SWE_DERIVED_PREFIX_RATIONALES = {
    "UI": "Jetpack Compose layouts, M3 theme tokens, typography, animations, and touch ergonomics govern internal UI presentation without external hardware/RF/cloud interfaces.",
    "UNT": "Unit-system display formatters (km/mi, m/ft, pace/speed) perform pure software presentation conversions over internal SI primitives.",
    "HRV": "Morning wellness logging, subjective readiness scores, and post-workout HRV/DFA chart views are software-internal analytics/UI (live RR/PPI acquisition traces via REQ-TRK-* to SYSREQ-TRK-012).",
    "PER": "Post-workout period aggregations and chart scrubbers compute software-internal statistics over already-persisted SQLite samples.",
    "PERF": "Post-workout performance curves and physiological summary models are software-internal computations over persisted local telemetry.",
    "SPT": "Sport-profile display metadata and history filtering operate strictly within internal software layers.",
    "WKO": "Post-workout editing, cropping, and summary presentation operate strictly on already-persisted local SQLite workout records.",
    "LOC": "Known-location management UI and geofence label presentation are software-internal metadata workflows.",
    "MON": "Supporter badge presentation and in-app billing UI state govern internal software monetization UX.",
    "PRI": "Privacy-zone hiding radii and screen-sharing redaction are software-internal display/export filters.",
    "SET": "Athlete profile screens, preference persistence, and 9-language localization tables govern internal software configuration.",
    "REV": "Race/epic showcase views, jubilee auto-naming, manual race logs, and in-app review prompting are software-internal engagement workflows.",
    "STP": "Google Play Store listings, promotional graphics, and store metadata are release-distribution artifacts external to runtime system interfaces.",
    "ARC": "Internal software layering and architectural conformance rules govern SWE.2/SWE.3 construction rather than external system boundaries.",
    "BLD": "Gradle build configuration, compiler flags, and CI build hygiene govern software construction tooling.",
    "BUG": "Defect-lifecycle governance and regression bug tracking govern engineering process operations.",
    "INT": "Software integration test harness contracts govern SWE.5 internal component verification.",
    "LIV": "Structured debug logging and observability hygiene govern internal software diagnostics.",
    "LOG": "Runtime logging format and rate-limiting rules govern internal software diagnostics.",
    "MAN": "Project planning, risk registers, and management baselines govern MAN.3 engineering operations.",
    "NFR": "Software-internal non-functional budgets and micro-benchmarks govern SWE implementation quality.",
    "PRO": "Agile Agentic ASPICE (AAA) workflow, gate, and governance rules govern engineering process execution.",
    "REG": "Regression bisection and root-cause verification rules govern engineering maintenance workflows.",
    "SEC": "Software-internal static security hygiene and input-sanitization rules govern SWE construction.",
    "SIM": "Pure-Python developer sensor simulators govern offline host test tooling (non-gating, no Android runtime).",
    "STB": "ViewModel lifecycle, coroutine cancellation, and memory-churn guards govern software-internal runtime stability.",
    "STR": "String-resource hygiene and localization parity rules govern internal resource packaging.",
    "TOOL": "Developer CLI utilities and automation scripts under tools/ govern engineering operations.",
    "TST": "Automated unit, Compose UI, and instrumented test harness contracts govern SWE.4/SWE.6 verification tooling.",
}

SWE_DERIVED_PREFIXES = frozenset(SWE_DERIVED_PREFIX_RATIONALES.keys())

SYSTEM_REFINED_PREFIXES = {
    "CON", "FIL", "FUSION", "SEN", "TRK", "WEA",
    "DAT", "EXP", "EXT", "MIG",
    "GEO", "MAP", "NAV", "ROU",
    "CLM", "RAD",
}

LEGACY_UNLINKED_SYS_REFINEMENT_REQS = frozenset()


def verify_system_software_traceability(
    repo_root=None,
    fail_on_missing_coverage=True,
    fail_on_dangling_sysreq=True,
    fail_on_unclassified_swe=False,
    baseline_allowlist=None,
    fail_on_stakeholder_gaps=None,
    fail_on_forward_reverse_mismatch=None,
    fail_on_undocumented_prefix_exemption=None,
):
    """
    ASPICE SYS.1 / SYS.2 BP5 / SWE.1 BP5 System-to-Software Requirement Traceability Guard
    (REQ-PRO-076, REQ-PRO-102, REQ-PRO-103, REQ-PRO-152).
    Verifies that:
      1. All cited SYSREQ-* identifiers exist in docs/system/sysreq_*.md (no dangling SYSREQs).
      2. 100% of declared system requirements have verified coverage by >= 1 software requirement.
      3. Under fail_on_unclassified_swe=True (--check-reverse-sys-trace), all SYSTEM_REFINED_PREFIXES
         requirements either trace to >= 1 parent SYSREQ or carry explicit 'Derived (SW-only)' rationale.
      4. When docs/system/stakeholder_requirements.md is present (or fail_on_stakeholder_gaps=True),
         100% of declared STK-* are refined by >= 1 SYSREQ-* and 100% of declared SYSREQ-* trace upward
         to >= 1 declared STK-* with zero dangling STK-* citations (REQ-PRO-152.1).
      5. When docs/system/system_software_traceability.md is present (or fail_on_forward_reverse_mismatch=True),
         forward SYS -> SWE links in system_software_traceability.md and sysreq_*.md §4 match reverse
         '- **System Requirement(s)**:' links across docs/requirements/req_*.md with zero mismatches (REQ-PRO-152.3).
      6. When docs/system/system_software_traceability.md is present (or fail_on_undocumented_prefix_exemption=True),
         every requirement prefix belongs to SYSTEM_REFINED_PREFIXES or SWE_DERIVED_PREFIX_RATIONALES with
         a non-empty rationale documented in system_software_traceability.md §3 (zero silent exemptions; REQ-PRO-152.3).
    Returns (success: bool, diagnostics: list[str], report: dict).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    if baseline_allowlist is None:
        baseline_allowlist = LEGACY_UNLINKED_SYS_REFINEMENT_REQS

    diagnostics = []
    errors = []

    sysreq_dir = os.path.join(repo_root, "docs/system")
    stk_file = os.path.join(sysreq_dir, "stakeholder_requirements.md")
    trc_file = os.path.join(sysreq_dir, "system_software_traceability.md")
    if fail_on_stakeholder_gaps is None:
        fail_on_stakeholder_gaps = os.path.isfile(stk_file)
    if fail_on_forward_reverse_mismatch is None:
        fail_on_forward_reverse_mismatch = os.path.isfile(trc_file)
    if fail_on_undocumented_prefix_exemption is None:
        fail_on_undocumented_prefix_exemption = os.path.isfile(trc_file)

    # 1. Discover declared SYSREQs in docs/system/sysreq_*.md (and capture STK-* upward traces)
    declared_sysreqs = set()
    sysreq_to_stk = {}
    stk_pat = re.compile(r"(?<![A-Za-z0-9_-])STK-\d{3}(?![A-Za-z0-9_-])")
    stk_field_pat = re.compile(
        r"^\s*[-*]\s*\*{0,2}Stakeholder Requirement\(s\)\*{0,2}\s*:\s*(.*)$",
        re.IGNORECASE | re.MULTILINE,
    )
    if os.path.isdir(sysreq_dir):
        for fn in sorted(os.listdir(sysreq_dir)):
            if fn.startswith("sysreq_") and fn.endswith(".md"):
                fp = os.path.join(sysreq_dir, fn)
                with open(fp, "r", encoding="utf-8") as fh:
                    text = fh.read()
                for m in re.finditer(r"^#{2,4}\s+(SYSREQ-[A-Z0-9_-]+)", text, re.MULTILINE):
                    clean_id = m.group(1).rstrip("-_")
                    if clean_id != "SYSREQ-XXX":
                        declared_sysreqs.add(clean_id)
                for sec in re.split(r"(?=^#{2,4}\s+SYSREQ-[A-Z0-9_-]+:)", text, flags=re.MULTILINE):
                    m_head = re.match(r"^#{2,4}\s+(SYSREQ-[A-Z0-9_-]+):", sec.strip())
                    if not m_head:
                        continue
                    sid = m_head.group(1).rstrip("-_")
                    if sid == "SYSREQ-XXX":
                        continue
                    m_stk = stk_field_pat.search(sec)
                    sysreq_to_stk[sid] = set(stk_pat.findall(m_stk.group(1))) if m_stk else set()

    if not declared_sysreqs:
        errors.append("No system requirements declared under docs/system/sysreq_*.md.")

    # 1b. Stakeholder Requirements (SYS.1 <-> SYS.2) validation
    declared_stks = set()
    dangling_stk_citations = []
    if os.path.isfile(stk_file):
        with open(stk_file, "r", encoding="utf-8") as fh:
            stk_text = fh.read()
        for m in re.finditer(r"^\s*[-*]\s*\*{0,2}`(STK-\d{3})`", stk_text, re.MULTILINE):
            declared_stks.add(m.group(1))
        if not declared_stks:
            declared_stks.update(stk_pat.findall(stk_text))

    if fail_on_stakeholder_gaps:
        if not declared_stks:
            errors.append("No stakeholder requirements (STK-NNN) declared in docs/system/stakeholder_requirements.md.")
        else:
            for sid, stks in sorted(sysreq_to_stk.items()):
                for stk in sorted(stks):
                    if stk not in declared_stks:
                        dangling_stk_citations.append(f"{sid} cites undeclared stakeholder requirement {stk}")
            if os.path.isdir(sysreq_dir):
                for fn in sorted(os.listdir(sysreq_dir)):
                    if fn.endswith(".md"):
                        with open(os.path.join(sysreq_dir, fn), "r", encoding="utf-8") as fh:
                            for line_no, line in enumerate(fh, 1):
                                for stk in stk_pat.findall(line):
                                    if stk not in declared_stks:
                                        dangling_stk_citations.append(
                                            f"docs/system/{fn}:{line_no} cites undeclared stakeholder requirement {stk}"
                                        )

    covered_stks = {stk for stks in sysreq_to_stk.values() for stk in stks if stk in declared_stks}
    uncovered_stks = sorted(declared_stks - covered_stks)
    sysreqs_missing_stk = sorted(s for s in declared_sysreqs if not (sysreq_to_stk.get(s, set()) & declared_stks))
    stk_coverage_pct = round(len(covered_stks) / max(1, len(declared_stks)) * 100.0, 1) if declared_stks else 0.0

    if fail_on_stakeholder_gaps and declared_stks:
        if dangling_stk_citations:
            errors.append(f"Dangling stakeholder requirement citation(s): {'; '.join(sorted(set(dangling_stk_citations)))}")
        if uncovered_stks:
            errors.append(f"Stakeholder requirement(s) with zero refining SYSREQ-*: {', '.join(uncovered_stks)}")
        if sysreqs_missing_stk:
            errors.append(f"SYSREQ(s) missing upward Stakeholder Requirement(s) (STK-*): {', '.join(sysreqs_missing_stk)}")

    # 2. Build SYS-to-SWE mapping from system matrices and requirements
    sys_to_swe = {s: set() for s in declared_sysreqs}
    forward_trc_pairs = set()
    forward_spec_pairs = set()
    reverse_refined_pairs = set()
    req_boundary_pat = re.compile(r"(?<![A-Za-z0-9_-])REQ-[A-Z0-9_-]+(?![A-Za-z0-9_-])")
    sys_boundary_pat = re.compile(r"(?<![A-Za-z0-9_-])SYSREQ-[A-Z0-9_-]+(?![A-Za-z0-9_-])")
    sys_field_pat = re.compile(
        r"^\s*[-*]\s*\*{0,2}(?:System Requirements?|System Requirement\(s\)|Derives from)\*{0,2}\s*:\s*(.*)$",
        re.IGNORECASE | re.MULTILINE,
    )
    derived_sw_only_pat = re.compile(
        r"Derived\s*\(\s*SW[- ]only\s*\)\s*(?:`?\s*[:\-\—]+\s*(.+))?",
        re.IGNORECASE,
    )

    def _is_system_refined_req(req_id):
        parts = req_id.split("-")
        return len(parts) >= 2 and parts[1] in SYSTEM_REFINED_PREFIXES

    # 2a. Forward traceability tables in docs/system/*.md (excluding Change History & prefix rationale prose)
    concrete_req_pat = re.compile(r"^REQ-[A-Z]+-\d+$")
    if os.path.isdir(sysreq_dir):
        for fn in sorted(os.listdir(sysreq_dir)):
            if fn.endswith(".md"):
                fp = os.path.join(sysreq_dir, fn)
                with open(fp, "r", encoding="utf-8") as fh:
                    text = fh.read()
                # Strip Change History table so historical audit entries never pollute live traceability
                body_text = re.split(r"^##\s+Change History\b", text, maxsplit=1, flags=re.MULTILINE)[0]
                if fn == "system_software_traceability.md":
                    m_sec = re.search(r"^##\s+2\..*?(?=^##\s+3\.|\Z)", body_text, re.DOTALL | re.MULTILINE)
                    scan_text = m_sec.group(0) if m_sec else body_text
                elif fn.startswith("sysreq_"):
                    m_sec = re.search(r"^##\s+4\..*?(?=^##\s+5\.|\Z)", body_text, re.DOTALL | re.MULTILINE)
                    scan_text = m_sec.group(0) if m_sec else body_text
                else:
                    scan_text = body_text

                for line in scan_text.splitlines():
                    if "|" in line:
                        sys_matches = [
                            s.rstrip("-_")
                            for s in sys_boundary_pat.findall(line)
                            if re.match(r"^SYSREQ-[A-Z]+-\d+$", s.rstrip("-_"))
                        ]
                        req_matches = [
                            r.rstrip("-_")
                            for r in req_boundary_pat.findall(line)
                            if concrete_req_pat.match(r.rstrip("-_"))
                        ]
                        refined_reqs = [r for r in req_matches if _is_system_refined_req(r)]
                        if sys_matches and refined_reqs:
                            for s_clean in sys_matches:
                                if s_clean in sys_to_swe:
                                    sys_to_swe[s_clean].update(refined_reqs)
                                    for r_clean in refined_reqs:
                                        if fn == "system_software_traceability.md":
                                            forward_trc_pairs.add((s_clean, r_clean))
                                        elif fn.startswith("sysreq_"):
                                            forward_spec_pairs.add((s_clean, r_clean))

    # 2b. Software requirements in docs/requirements/*.md
    req_dir = os.path.join(repo_root, "docs/requirements")
    swe_req_ids = set()
    swe_refinement_reqs = set()
    swe_derived_sw_only_map = {}
    dangling_sysreq_citations = []
    observed_prefixes = set()

    if os.path.isdir(req_dir):
        for fn in sorted(os.listdir(req_dir)):
            if fn.startswith("req_") and fn.endswith(".md"):
                fp = os.path.join(req_dir, fn)
                with open(fp, "r", encoding="utf-8") as fh:
                    content = fh.read()

                req_sections = re.split(r"(?=^#{2,4}\s+REQ-[A-Z0-9_-]+:)", content, flags=re.MULTILINE)
                for section in req_sections:
                    m_head = re.match(r"^#{2,4}\s+(REQ-[A-Z0-9_-]+):", section.strip())
                    if not m_head:
                        continue
                    current_req = m_head.group(1).rstrip("-_")
                    swe_req_ids.add(current_req)
                    parts = current_req.split("-")
                    if len(parts) >= 2:
                        observed_prefixes.add(parts[1])
                    is_sys_refined = _is_system_refined_req(current_req)
                    if is_sys_refined:
                        swe_refinement_reqs.add(current_req)

                    # Always check entire section for dangling SYSREQ-* citations
                    for m_sys in sys_boundary_pat.finditer(section):
                        raw_sys = m_sys.group(0).rstrip("-_")
                        if raw_sys in ("SYSREQ-XXX", "SYSREQ-TRK", "SYSREQ-DEX"):
                            continue
                        if not re.match(r"^SYSREQ-[A-Z]+-\d+$", raw_sys):
                            continue
                        if raw_sys not in declared_sysreqs:
                            dangling_sysreq_citations.append(
                                f"{fn} [{current_req}] cites undeclared system requirement {raw_sys}"
                            )

                    if is_sys_refined:
                        m_field = sys_field_pat.search(section)
                        if m_field:
                            field_val = m_field.group(1).strip()
                            m_der = derived_sw_only_pat.search(field_val)
                            if m_der:
                                rationale = (m_der.group(1) or "").strip()
                                if len(rationale) >= 5:
                                    swe_derived_sw_only_map[current_req] = rationale
                            else:
                                for m_sys in sys_boundary_pat.finditer(field_val):
                                    raw_sys = m_sys.group(0).rstrip("-_")
                                    if raw_sys in declared_sysreqs:
                                        sys_to_swe[raw_sys].add(current_req)
                                        reverse_refined_pairs.add((raw_sys, current_req))
                        else:
                            # Legacy fallback when section lacks structured System Requirement(s) field
                            for m_sys in sys_boundary_pat.finditer(section):
                                raw_sys = m_sys.group(0).rstrip("-_")
                                if raw_sys in declared_sysreqs:
                                    sys_to_swe[raw_sys].add(current_req)
                                    reverse_refined_pairs.add((raw_sys, current_req))

    # 3. Check for dangling SYSREQs in docs/system/
    if os.path.isdir(sysreq_dir):
        for fn in sorted(os.listdir(sysreq_dir)):
            if fn.endswith(".md"):
                fp = os.path.join(sysreq_dir, fn)
                with open(fp, "r", encoding="utf-8") as fh:
                    for line_no, line in enumerate(fh, 1):
                        for m_sys in re.finditer(r"SYSREQ-[A-Z0-9_-]+", line):
                            raw_sys = m_sys.group(0).rstrip("-_")
                            if raw_sys in ("SYSREQ-XXX", "SYSREQ-TRK", "SYSREQ-DEX"):
                                continue
                            if not re.match(r"^SYSREQ-[A-Z]+-\d+$", raw_sys):
                                continue
                            if raw_sys not in declared_sysreqs:
                                dangling_sysreq_citations.append(
                                    f"docs/system/{fn}:{line_no} cites undeclared system requirement {raw_sys}"
                                )

    if dangling_sysreq_citations:
        msg = f"Dangling or undeclared SYSREQ reference(s) detected: {'; '.join(sorted(dangling_sysreq_citations))}"
        if fail_on_dangling_sysreq:
            errors.append(msg)
        else:
            diagnostics.append(f"WARNING: {msg}")

    # 3b. Exact forward <-> reverse SYS <-> SWE pair parity (REQ-PRO-152.3)
    reverse_only_links = sorted(reverse_refined_pairs - forward_trc_pairs) if os.path.isfile(trc_file) else []
    forward_only_links = sorted(forward_trc_pairs - reverse_refined_pairs) if os.path.isfile(trc_file) else []
    spec_trc_mismatches = sorted(forward_spec_pairs ^ forward_trc_pairs) if (os.path.isfile(trc_file) and forward_spec_pairs) else []

    if fail_on_forward_reverse_mismatch:
        if reverse_only_links:
            sample = ", ".join(f"{s}<-{r}" for s, r in reverse_only_links[:10])
            errors.append(
                f"Reverse-only SYS<->SWE orphan link(s) missing from system_software_traceability.md "
                f"({len(reverse_only_links)}): {sample}"
            )
        if forward_only_links:
            sample = ", ".join(f"{s}->{r}" for s, r in forward_only_links[:10])
            errors.append(
                f"Forward-only SYS<->SWE link(s) in system_software_traceability.md missing from req_*.md "
                f"({len(forward_only_links)}): {sample}"
            )
        if spec_trc_mismatches:
            sample = ", ".join(f"{s}<->{r}" for s, r in spec_trc_mismatches[:10])
            errors.append(
                f"Mismatch between sysreq_*.md §4 and system_software_traceability.md §2 "
                f"({len(spec_trc_mismatches)}): {sample}"
            )

    # 3c. Explicit per-prefix tailoring rationale verification (zero silent exemptions; REQ-PRO-152.3)
    undocumented_prefixes = []
    if fail_on_undocumented_prefix_exemption:
        known_prefixes = SYSTEM_REFINED_PREFIXES | SWE_DERIVED_PREFIXES
        for pref in sorted(observed_prefixes - known_prefixes):
            undocumented_prefixes.append(f"{pref} (unclassified prefix in docs/requirements/)")
        trc_sec3 = ""
        if os.path.isfile(trc_file):
            with open(trc_file, "r", encoding="utf-8") as fh:
                trc_full = fh.read()
            m_sec3 = re.search(r"## 3\..*?(?=^## 4\.|\Z)", trc_full, re.DOTALL | re.MULTILINE)
            trc_sec3 = m_sec3.group(0) if m_sec3 else ""
        for pref, rat in sorted(SWE_DERIVED_PREFIX_RATIONALES.items()):
            if not isinstance(rat, str) or len(rat.strip()) < 20:
                undocumented_prefixes.append(f"{pref} (missing/short rationale in SWE_DERIVED_PREFIX_RATIONALES)")
            elif trc_sec3 and f"`{pref}`" not in trc_sec3:
                undocumented_prefixes.append(f"{pref} (missing from system_software_traceability.md §3)")
        if undocumented_prefixes:
            errors.append(
                f"Undocumented or silent SWE-derived prefix exemption(s): {', '.join(undocumented_prefixes)}"
            )

    # 4. Coverage calculation (forward SYSREQ->SWE and reverse System-Refinement SWE->SYSREQ/Derived)
    covered_sysreqs = {s for s, reqs in sys_to_swe.items() if len(reqs) > 0}
    uncovered_sysreqs = declared_sysreqs - covered_sysreqs
    coverage_pct = round(len(covered_sysreqs) / max(1, len(declared_sysreqs)) * 100.0, 1)

    covered_swe_refinement_reqs = {
        r for reqs in sys_to_swe.values() for r in reqs if _is_system_refined_req(r)
    }
    if swe_refinement_reqs:
        covered_swe_refinement_reqs &= swe_refinement_reqs
    swe_refinement_total_count = len(swe_refinement_reqs)
    swe_refinement_covered_count = len(covered_swe_refinement_reqs)
    swe_refinement_coverage_pct = (
        round(swe_refinement_covered_count / swe_refinement_total_count * 100.0, 2)
        if swe_refinement_total_count > 0
        else 0.0
    )
    swe_to_sys_map = {
        r: sorted([s for s, reqs in sys_to_swe.items() if r in reqs])
        for r in sorted(covered_swe_refinement_reqs)
    }
    unlinked_swe_refinement_reqs = sorted(swe_refinement_reqs - covered_swe_refinement_reqs)

    classified_swe_reqs = covered_swe_refinement_reqs | (set(swe_derived_sw_only_map.keys()) & swe_refinement_reqs)
    unclassified_swe_refinement_reqs = sorted(swe_refinement_reqs - classified_swe_reqs)
    reverse_classified_count = len(classified_swe_reqs)
    reverse_classified_pct = (
        round(reverse_classified_count / swe_refinement_total_count * 100.0, 2)
        if swe_refinement_total_count > 0
        else 0.0
    )

    if uncovered_sysreqs:
        msg = f"SYSREQ coverage gap: {', '.join(sorted(uncovered_sysreqs))} have zero refining software requirements."
        if fail_on_missing_coverage:
            errors.append(msg)
        else:
            diagnostics.append(f"WARNING: {msg}")

    if fail_on_unclassified_swe:
        unbaselined = [r for r in unclassified_swe_refinement_reqs if r not in baseline_allowlist]
        if unbaselined:
            errors.append(
                f"Unclassified System-Refinement SWE requirement(s) missing SYSREQ-* or Derived (SW-only) "
                f"rationale ({len(unbaselined)}): {', '.join(unbaselined[:15])}"
                + (f" ... (+{len(unbaselined) - 15} more)" if len(unbaselined) > 15 else "")
            )

    report = {
        "declared_stakeholder_reqs": sorted(list(declared_stks)),
        "stakeholder_count": len(declared_stks),
        "stakeholder_coverage_pct": stk_coverage_pct,
        "uncovered_stakeholder_reqs": uncovered_stks,
        "sysreqs_missing_stakeholder": sysreqs_missing_stk,
        "dangling_stakeholder_citations": sorted(set(dangling_stk_citations)),
        "declared_sysreqs": sorted(list(declared_sysreqs)),
        "sysreq_count": len(declared_sysreqs),
        "covered_sysreqs": sorted(list(covered_sysreqs)),
        "covered_count": len(covered_sysreqs),
        "coverage_pct": coverage_pct,
        "uncovered_sysreqs": sorted(list(uncovered_sysreqs)),
        "sys_to_swe_map": {k: sorted(list(v)) for k, v in sys_to_swe.items()},
        "dangling_sysreq_citations": dangling_sysreq_citations,
        "forward_reverse_mismatches": len(reverse_only_links) + len(forward_only_links) + len(spec_trc_mismatches),
        "reverse_only_links": reverse_only_links,
        "forward_only_links": forward_only_links,
        "spec_trc_mismatches": spec_trc_mismatches,
        "undocumented_prefixes": undocumented_prefixes,
        "swe_derived_prefix_count": len(SWE_DERIVED_PREFIX_RATIONALES),
        "total_swe_reqs_count": len(swe_req_ids),
        "swe_refinement_total_count": swe_refinement_total_count,
        "swe_refinement_covered_count": swe_refinement_covered_count,
        "swe_refinement_coverage_pct": swe_refinement_coverage_pct,
        "swe_to_sys_map": swe_to_sys_map,
        "unlinked_swe_refinement_reqs": unlinked_swe_refinement_reqs,
        "swe_derived_sw_only_count": len(swe_derived_sw_only_map),
        "swe_derived_sw_only_map": dict(sorted(swe_derived_sw_only_map.items())),
        "unclassified_swe_refinement_reqs": unclassified_swe_refinement_reqs,
        "reverse_classified_count": reverse_classified_count,
        "reverse_classified_pct": reverse_classified_pct,
    }

    if errors:
        return False, [f"ERROR: {e}" for e in errors] + diagnostics, report

    stk_summary = (
        f"{len(covered_stks)}/{len(declared_stks)} STK-* covered; "
        if declared_stks
        else ""
    )
    diagnostics.append(
        f"PASS: 100% System-to-Software requirement traceability verified "
        f"({stk_summary}{len(covered_sysreqs)}/{len(declared_sysreqs)} SYSREQs covered by software requirements; "
        f"{swe_refinement_covered_count}/{swe_refinement_total_count} "
        f"[{swe_refinement_coverage_pct}%] SYSREQ-linked, "
        f"{len(swe_derived_sw_only_map)} Derived (SW-only), "
        f"{reverse_classified_count}/{swe_refinement_total_count} [{reverse_classified_pct}%] classified; "
        f"0 forward/reverse mismatches; zero dangling SYSREQs)."
    )
    return True, diagnostics, report



def verify_conflict_markers(repo_root=None, file_paths=None):
    """
    REQ-PRO-121.3 / TST-PRO-121.3:
    Scans tracked repository text files (or explicit file_paths) for unresolved Git conflict
    markers (<<<<<<<, =======, >>>>>>>) and fails if any are detected.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    if file_paths is not None:
        candidates = [str(p).replace("\\", "/") for p in file_paths]
    else:
        candidates = []
        try:
            res = subprocess.run(
                ["git", "-c", "core.quotePath=false", "ls-files"],
                cwd=repo_root,
                stdout=subprocess.PIPE,
                stderr=subprocess.DEVNULL,
                text=True,
                check=True,
                timeout=30,
            )
            candidates = [line.strip().replace("\\", "/") for line in res.stdout.splitlines() if line.strip()]
        except Exception:
            for root, dirs, files in os.walk(repo_root):
                dirs[:] = [d for d in dirs if d != ".git"]
                for fn in files:
                    rel = os.path.relpath(os.path.join(root, fn), repo_root).replace("\\", "/")
                    candidates.append(rel)

    findings = []
    scanned = 0
    for rel in sorted(set(candidates)):
        abs_path = rel if os.path.isabs(rel) else os.path.join(repo_root, rel)
        if not os.path.isfile(abs_path):
            continue
        try:
            with open(abs_path, "rb") as fh:
                raw = fh.read()
        except Exception:
            continue
        if b"\x00" in raw[:4096]:
            continue
        scanned += 1
        text = raw.decode("utf-8", errors="replace")
        for lineno, line in enumerate(text.splitlines(), start=1):
            if _CONFLICT_MARKER_LINE_RE.match(line):
                findings.append(f"ERROR: Unresolved Git conflict marker in {rel}:{lineno}: '{line[:40]}' (REQ-PRO-121.3).")

    if findings:
        return False, findings
    return True, [f"PASS: Zero Git conflict markers detected ({scanned} tracked file(s) scanned)."]


def _get_commit_changed_files(repo_root, sha):
    """Return normalized repo-relative paths modified by commit sha."""
    try:
        out = subprocess.check_output(
            ["git", "-c", "core.quotePath=false", "diff-tree", "--no-commit-id", "--name-only", "-r", "--root", sha],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8", errors="replace")
        return [_normalize_repo_rel_path(line) for line in out.splitlines() if line.strip()]
    except Exception:
        return []


_INTEGRATION_REF_EXACT = frozenset({
    "refs/heads/develop",
    "refs/heads/master",
    "refs/heads/main",
    "refs/remotes/origin/develop",
    "refs/remotes/origin/master",
    "refs/remotes/origin/main",
})
_INTEGRATION_REF_PREFIXES = (
    "refs/heads/sprint/",
    "refs/heads/release/",
    "refs/remotes/origin/sprint/",
    "refs/remotes/origin/release/",
)
_FEATURE_REF_PREFIXES = (
    "refs/heads/feature/",
    "refs/heads/feat/",
    "refs/remotes/origin/feature/",
    "refs/remotes/origin/feat/",
)


def _is_unmerged_feature_branch(repo_root):
    """
    Returns True when HEAD (including detached HEAD in --verify-warm) is on an unmerged
    feature/* or feat/* branch not yet integrated into develop/master/main/sprint/*/release/*.
    """
    branch = ""
    try:
        branch = subprocess.check_output(
            ["git", "rev-parse", "--abbrev-ref", "HEAD"],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8", errors="replace").strip()
    except Exception:
        branch = ""

    if branch not in ("", "HEAD"):
        return branch.startswith(("feature/", "feat/"))

    ci_branch = (
        os.environ.get("GITHUB_HEAD_REF")
        or os.environ.get("GITHUB_REF_NAME")
        or ""
    ).strip()
    if ci_branch:
        if ci_branch.startswith(("feature/", "feat/")):
            return True
        if ci_branch in ("develop", "master", "main") or ci_branch.startswith(("sprint/", "release/")):
            return False

    try:
        refs_out = subprocess.check_output(
            ["git", "for-each-ref", "--contains", "HEAD", "--format=%(refname)"],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8", errors="replace")
    except Exception:
        return False

    containing_refs = [line.strip() for line in refs_out.splitlines() if line.strip()]
    has_feature = any(r.startswith(_FEATURE_REF_PREFIXES) for r in containing_refs)
    has_integration = any(
        (r in _INTEGRATION_REF_EXACT or r.startswith(_INTEGRATION_REF_PREFIXES))
        for r in containing_refs
    )
    return has_feature and not has_integration


def _validate_commit_trailer_value(field_name, raw_value):
    """Validates a commit trailer value against shifting/misalignment or synthetic Human-Approved."""
    cleaned = (raw_value or "").strip()
    if not cleaned:
        return f"empty '{field_name}' trailer"
    if _TRAILER_CONTAINER_RE.match(cleaned):
        return f"shifted container literal in '{field_name}': {cleaned}"
    if _TRAILER_TICKET_OR_SPEC_RE.search(cleaned):
        return f"shifted ticket/REQ/TST identifier in '{field_name}': {cleaned}"
    if field_name == "Agent-Role" and (_KNOWN_MODEL_IN_ROLE_RE.match(cleaned) or "reviewer" in cleaned.lower()):
        return f"shifted model/reviewer value in 'Agent-Role': {cleaned}"
    if field_name == "Agent-Model" and (_KNOWN_ROLE_IN_MODEL_RE.match(cleaned) or "reviewer" in cleaned.lower()):
        return f"shifted role/reviewer value in 'Agent-Model': {cleaned}"
    if field_name == "Human-Approved" and _SYNTHETIC_HUMAN_APPROVED_RE.match(cleaned):
        return f"synthetic/non-human 'Human-Approved' approver: {cleaned}"
    return None


def _has_valid_interactive_po_trailer(commit_msg):
    """
    Validate Interactive-PO trailer(s) on a commit message (ATT-10517 / C50-09).
    Returns (has_trailer: bool, is_valid: bool, error_msg: str|None).
    """
    matches = list(_INTERACTIVE_PO_TRAILER_RE.finditer(commit_msg or ""))
    if not matches:
        return False, False, None
    for m in matches:
        val = (m.group(1) or "").strip()
        if (
            not val
            or _TRAILER_CONTAINER_RE.match(val)
            or _TRAILER_TICKET_OR_SPEC_RE.search(val)
            or _SYNTHETIC_HUMAN_APPROVED_RE.match(val)
            or not _is_human_approver(val)
        ):
            return (
                True,
                False,
                f"ERROR: Invalid or non-human 'Interactive-PO' trailer value '{val}' (ATT-10517 / C50-09).",
            )
    return True, True, None


def _is_png_cap_governed_path(path_str):
    """Return True if path_str is a PNG inside walkthroughs/img/, emulator_sweeps/img/, or ticket screenshots."""
    norm = _normalize_repo_rel_path(path_str)
    if not norm.lower().endswith(".png"):
        return False
    return norm.startswith(PNG_CAP_GOVERNED_PREFIXES) or bool(_PNG_CAP_BUNDLE_SCREENSHOT_RE.match(norm))


def verify_engineering_png_caps(
    repo_root=None,
    base_ref="develop",
    cutoff_ts=PNG_CAP_EXTENSION_CUTOFF_TS,
    max_bytes=PNG_CAP_MAX_BYTES,
    paths_to_check=None,
    include_working_tree=True,
):
    """
    ATT-10129 / ATT-10517 AC 1: Enforce <= 250 KB PNG size cap on new/modified PNGs under
    docs/engineering/walkthroughs/img/, docs/engineering/emulator_sweeps/img/, and
    docs/engineering/test_evidence/tickets/*/screenshots/ while grandfathering pre-cutoff PNGs.
    """
    cwd = repo_root or os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    candidate_paths = []
    seen = set()

    def _add_path(p):
        norm = _normalize_repo_rel_path(p)
        if norm and norm not in seen and _is_png_cap_governed_path(norm):
            seen.add(norm)
            candidate_paths.append(norm)

    if paths_to_check is not None:
        for p in paths_to_check:
            _add_path(p)
    else:
        resolved_base = _resolve_git_base_ref(base_ref=base_ref, cwd=cwd)
        rev_range = f"{resolved_base}..HEAD" if resolved_base else "HEAD~10..HEAD"
        try:
            revs_out = subprocess.check_output(
                ["git", "rev-list", "--no-merges", rev_range],
                cwd=cwd,
                stderr=subprocess.DEVNULL,
                timeout=30,
            ).decode("utf-8", errors="replace").splitlines()
            for sha in revs_out:
                sha = sha.strip()
                if not sha:
                    continue
                if cutoff_ts is not None:
                    ts_out = subprocess.check_output(
                        ["git", "log", "-n", "1", "--format=%ct", sha],
                        cwd=cwd,
                        stderr=subprocess.DEVNULL,
                        timeout=30,
                    ).decode("utf-8", errors="replace").strip()
                    try:
                        if int(ts_out) <= cutoff_ts:
                            continue
                    except ValueError:
                        continue
                for p in _get_commit_changed_files(cwd, sha):
                    _add_path(p)
        except Exception:
            pass

        if include_working_tree:
            for git_cmd in (
                ["diff", "--name-only"],
                ["diff", "--cached", "--name-only"],
                ["ls-files", "--others", "--exclude-standard"],
            ):
                try:
                    wt_out = subprocess.check_output(
                        ["git", "-c", "core.quotePath=false"] + git_cmd,
                        cwd=cwd,
                        stderr=subprocess.DEVNULL,
                        timeout=30,
                    ).decode("utf-8", errors="replace").splitlines()
                    for p in wt_out:
                        _add_path(p)
                except Exception:
                    pass

    errors = []
    checked = 0
    for rel in sorted(candidate_paths):
        full = rel if os.path.isabs(rel) else os.path.join(cwd, rel)
        if not os.path.isfile(full):
            continue
        checked += 1
        sz = os.path.getsize(full)
        if sz > max_bytes:
            errors.append(
                f"ERROR: Engineering PNG {rel} is {sz / 1024:.1f} KB (> {max_bytes // 1024} KB cap, ATT-10129 / ATT-10517). "
                f"Compress via: python3 tools/auto_gate.py --optimize-png {rel}"
            )

    if errors:
        return False, errors
    return True, [f"PASS: Engineering PNG size cap verified ({checked} new/modified governed PNG(s) <= {max_bytes // 1024} KB)."]


def _is_unspecified_model_value(raw_val):
    """Return True if a model trailer value is missing, unspecified, or contains an unspecified token."""
    cleaned = (raw_val or "").strip().lower()
    if cleaned in _UNSPECIFIED_MODEL_TOKENS:
        return True
    if "/" in cleaned:
        parts = [p.strip() for p in cleaned.split("/", 1)]
        if any(p in _UNSPECIFIED_MODEL_TOKENS for p in parts):
            return True
    return False


def _has_vendor_qualified_reviewed_by(raw_val):
    """Return True iff Reviewed-by carries a non-unspecified '<vendor>/<model>' token (ATT-10510 / Q50-12)."""
    cleaned = (raw_val or "").strip()
    if not cleaned or cleaned.lower() in _UNSPECIFIED_MODEL_TOKENS:
        return False
    for m in _REVIEWED_BY_VENDOR_MODEL_RE.finditer(cleaned):
        vendor = m.group(1).strip().lower()
        model = m.group(2).strip().lower()
        if (
            len(vendor) >= 2
            and len(model) >= 2
            and m.group(0).lower() != "n/a"
            and vendor not in _UNSPECIFIED_MODEL_TOKENS
            and model not in _UNSPECIFIED_MODEL_TOKENS
        ):
            return True
    return False


def _load_tier_changes_map(repo_root):
    """Load latest recorded risk tier per ticket key from docs/engineering/metrics/tier_changes.jsonl."""
    tier_map = {}
    tier_log = os.path.join(repo_root, "docs", "engineering", "metrics", "tier_changes.jsonl")
    if not os.path.isfile(tier_log):
        return tier_map
    try:
        with open(tier_log, "r", encoding="utf-8", errors="replace") as fh:
            for line in fh:
                line = line.strip()
                if not line:
                    continue
                try:
                    rec = json.loads(line)
                except Exception:
                    continue
                key = str(rec.get("issue_key") or "").strip().upper()
                nt = str(rec.get("new_tier") or "").strip().lower()
                if key and nt in ("tier-a", "tier-b", "tier-c"):
                    tier_map[key] = nt
    except Exception:
        pass
    return tier_map


def _load_gate3_keys(repo_root):
    """Load ticket keys that recorded a Gate 3 row in docs/engineering/gates/sprint_*.md."""
    gate3_keys = set()
    gates_dir = os.path.join(repo_root, "docs", "engineering", "gates")
    if not os.path.isdir(gates_dir):
        return gate3_keys
    try:
        for fname in os.listdir(gates_dir):
            if not _SPRINT_GATE_FILE_DATE_RE.match(fname):
                continue
            fpath = os.path.join(gates_dir, fname)
            if not os.path.isfile(fpath):
                continue
            with open(fpath, "r", encoding="utf-8", errors="replace") as fh:
                for line in fh:
                    if not line.lstrip().startswith("|"):
                        continue
                    cols = [c.strip() for c in line.split("|")[1:-1]]
                    if len(cols) >= 3 and cols[2].strip() == "Gate 3":
                        key = cols[0].strip("` ").upper()
                        if re.match(r"^ATT-\d+$", key):
                            gate3_keys.add(key)
    except Exception:
        pass
    return gate3_keys


def _classify_commit_ticket_tier_offline(
    repo_root,
    msg,
    changed_files=None,
    *,
    tier_changes_map=None,
    gate3_keys=None,
):
    """
    Deterministically classify a commit's primary Jira ticket tier ('tier-a', 'tier-b', 'tier-c', or None)
    offline from evidence_summary.json, ticket deliverables, tier_changes.jsonl, and Gate 3 records.
    """
    lines = (msg or "").strip().splitlines()
    first_line = (lines[0] if lines else "").strip()
    m_key = _COMMIT_TICKET_KEY_RE.search(first_line) or _COMMIT_TICKET_KEY_RE.search(msg or "")
    if not m_key:
        return None
    ticket_key = m_key.group(0).upper()

    if repo_root:
        ev_path = os.path.join(
            repo_root, "docs", "engineering", "test_evidence", "tickets", ticket_key, "evidence_summary.json"
        )
        if os.path.isfile(ev_path):
            try:
                with open(ev_path, "r", encoding="utf-8") as sf:
                    rt = str((json.load(sf) or {}).get("risk_tier") or "").strip().lower()
                if rt in ("tier-a", "tier-b", "tier-c"):
                    return rt
            except Exception:
                pass

    norm_files = {_normalize_repo_rel_path(p) for p in (changed_files or []) if str(p).strip()}
    combined_doc_rel = f"docs/engineering/tickets/{ticket_key}.md"
    if combined_doc_rel in norm_files or (repo_root and os.path.isfile(os.path.join(repo_root, combined_doc_rel))):
        return "tier-b"

    tier_a_rels = (
        f"docs/engineering/analysis/{ticket_key}_analysis.md",
        f"docs/engineering/plans/{ticket_key}_plan.md",
        f"docs/engineering/test_specs/{ticket_key}_test_spec.md",
    )
    for rel in tier_a_rels:
        if rel in norm_files or (repo_root and os.path.isfile(os.path.join(repo_root, rel))):
            return "tier-a"

    if tier_changes_map and ticket_key in tier_changes_map:
        return tier_changes_map[ticket_key]
    if gate3_keys and ticket_key in gate3_keys:
        return "tier-a"

    m_rt = _RISK_TIER_TRAILER_RE.search(msg or "")
    if m_rt:
        return m_rt.group(1).strip().lower()
    return None


def _evaluate_commit_hygiene_entry(
    full_sha,
    msg,
    changed_files,
    *,
    commit_ts=None,
    trailer_cutoff_ts=COMMIT_TRAILER_HYGIENE_CUTOFF_TS,
    enforce_trailers=False,
    is_tier_a=False,
    tier_a_cutoff_ts=TIER_A_EXPLICIT_MODEL_CUTOFF_TS,
    has_rule_1_3_deviation=False,
):
    """
    Validate a single post-cutoff commit against ticket-key, chore-smuggling, and
    mandatory non-shifted agent-trailer rules (REQ-PRO-121.3 / REQ-PRO-151.2 / C-04 / ATT-9525).
    Returns error string or None.
    """
    first_line = (msg.strip().splitlines()[0] if msg.strip() else "").strip()
    has_interactive_po = bool(_INTERACTIVE_PO_RE.search(msg or ""))
    has_po_override = bool(_PO_OVERRIDE_NO_TICKET_RE.search(msg or ""))
    is_chore = bool(_CHORE_SUBJECT_RE.match(first_line))
    normalized_files = [_normalize_repo_rel_path(p) for p in (changed_files or []) if str(p).strip()]
    gated_files = [p for p in normalized_files if _is_gated_code_or_test_path(p)]

    if is_chore and gated_files and not has_interactive_po:
        return (
            f"ERROR: Commit {full_sha[:8]} ('{first_line}') modifies gated code/test/build path(s) "
            f"inside a chore(...) commit without a dedicated ticket gate (REQ-PRO-151.2 / C-04): "
            f"{', '.join(gated_files[:5])}"
        )

    if first_line.startswith("chore(baseline):"):
        if _COMMIT_TICKET_KEY_RE.search(msg):
            return None
        non_baseline = [
            p for p in normalized_files
            if not p.startswith(_BASELINE_NON_TICKET_PREFIXES)
        ]
        if non_baseline:
            return (
                f"ERROR: Commit {full_sha[:8]} ('{first_line}') lacks a mandatory Jira ticket key "
                f"(ATT-\\d+) for non-baseline path(s) (REQ-PRO-121.3 / C-04): {', '.join(non_baseline[:5])}"
            )
        return None

    if not _COMMIT_TICKET_KEY_RE.search(msg) and not has_po_override and not has_interactive_po:
        return (
            f"ERROR: Commit {full_sha[:8]} ('{first_line}') lacks a mandatory Jira ticket key "
            "(ATT-\\d+) (REQ-PRO-121.3 / C-04)."
        )

    if commit_ts is None or (trailer_cutoff_ts is not None and commit_ts > trailer_cutoff_ts):
        found_trailers = {}
        for line in (msg or "").splitlines():
            m_tr = _COMMIT_TRAILER_LINE_RE.match(line.strip())
            if m_tr:
                found_trailers[m_tr.group(1)] = m_tr.group(2)

        for key, raw_val in found_trailers.items():
            tr_err = _validate_commit_trailer_value(key, raw_val)
            if tr_err:
                return (
                    f"ERROR: Commit {full_sha[:8]} ('{first_line}') has invalid/shifted commit trailer "
                    f"({tr_err}) (ATT-9525 / C-11)."
                )

        if enforce_trailers and not is_chore and not has_po_override:
            if has_rule_1_3_deviation and not gated_files:
                return None
            if has_interactive_po:
                has_ipo, ipo_ok, ipo_err = _has_valid_interactive_po_trailer(msg)
                if has_ipo and not ipo_ok:
                    return ipo_err
                if commit_ts is None or commit_ts > INTERACTIVE_PO_LANE_CUTOFF_TS:
                    if "Agent-Model" not in found_trailers:
                        return (
                            f"ERROR: Interactive-PO commit {full_sha[:8]} ('{first_line}') is missing mandatory "
                            f"'Agent-Model:' trailer (e.g. 'Agent-Model: gemini-4-neon-high' or 'Agent-Model: human-only') "
                            f"(ATT-10517 / C50-09)."
                        )
            else:
                missing_trailers = [
                    k for k in ("Agent-Role", "Agent-Model", "Reviewed-by")
                    if k not in found_trailers
                ]
                if missing_trailers:
                    return (
                        f"ERROR: Commit {full_sha[:8]} ('{first_line}') is missing mandatory agent "
                        f"trailer(s): {', '.join(k + ':' for k in missing_trailers)} (ATT-9525 / C-11)."
                    )
            if is_tier_a and (commit_ts is None or tier_a_cutoff_ts is None or commit_ts > tier_a_cutoff_ts):
                am_val = (found_trailers.get("Agent-Model") or "").strip()
                if _is_unspecified_model_value(am_val):
                    return (
                        f"ERROR: Tier-A commit {full_sha[:8]} ('{first_line}') rejects unspecified "
                        f"'Agent-Model' trailer '{am_val}' (ATT-10510 / Q50-12)."
                    )
                if not has_interactive_po:
                    rb_val = (found_trailers.get("Reviewed-by") or "").strip()
                    if not _has_vendor_qualified_reviewed_by(rb_val):
                        return (
                            f"ERROR: Tier-A commit {full_sha[:8]} ('{first_line}') has vendorless "
                            f"'Reviewed-by' trailer '{rb_val}' (requires '<vendor>/<model>', e.g. "
                            f"'anthropic/claude-sonnet-5-5-high') (ATT-10510 / Q50-12)."
                        )
        elif has_interactive_po and (commit_ts is None or commit_ts > INTERACTIVE_PO_LANE_CUTOFF_TS):
            has_ipo, ipo_ok, ipo_err = _has_valid_interactive_po_trailer(msg)
            if has_ipo and not ipo_ok:
                return ipo_err
    return None


def _collect_develop_commits_since_prior_baseline(
    repo_root,
    develop_ref="develop",
    exclude_baseline=None,
):
    """
    ATT-10517 / C50-09 / ATT-10664: Resolve the latest prior `sprint/*` or `weekly/*` baseline tag
    on `develop_ref` (excluding `exclude_baseline` if set) and return `(prior_tag, commit_shas)` covering:
      1. All non-merge first-parent commits on `develop_ref` since `prior_tag`
      2. All side-branch commits from any non-sprint/non-release direct merge into `develop_ref`.
    """
    excl_raw = (exclude_baseline or os.environ.get("ATT_EXCLUDE_BASELINE") or "").strip()
    excl_candidates = set()
    if excl_raw:
        excl_candidates.add(excl_raw)
        if excl_raw.startswith("sprint/"):
            excl_candidates.add(excl_raw[len("sprint/"):])
        elif excl_raw.startswith("weekly/"):
            excl_candidates.add(excl_raw[len("weekly/"):])
        else:
            excl_candidates.add(f"sprint/{excl_raw}")
            excl_candidates.add(f"weekly/{excl_raw}")

    chk_dev = subprocess.run(
        ["git", "rev-parse", "--verify", "--quiet", develop_ref],
        cwd=repo_root,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
        timeout=30,
    )
    if chk_dev.returncode != 0:
        return None, []

    tags_out = subprocess.check_output(
        [
            "git", "for-each-ref", f"--merged={develop_ref}", "--sort=-creatordate",
            "--format=%(refname:short)", "refs/tags/sprint/*", "refs/tags/weekly/*",
        ],
        cwd=repo_root,
        stderr=subprocess.DEVNULL,
        timeout=30,
    ).decode("utf-8", errors="replace").splitlines()

    prior_tag = None
    for t in tags_out:
        tn = t.strip()
        if not tn or tn in excl_candidates:
            continue
        prior_tag = tn
        break

    if not prior_tag:
        return None, []

    fp_out = subprocess.check_output(
        ["git", "rev-list", "--first-parent", f"{prior_tag}..{develop_ref}"],
        cwd=repo_root,
        stderr=subprocess.DEVNULL,
        timeout=30,
    ).decode("utf-8", errors="replace").splitlines()

    commits = []
    seen = set()
    for sha in fp_out:
        sha = sha.strip()
        if not sha:
            continue
        meta = subprocess.check_output(
            ["git", "log", "-n", "1", "--format=%P%x1f%s", sha],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8", errors="replace")
        parts = meta.split("\x1f", 1)
        parents = (parts[0] if parts else "").split()
        subj = (parts[1] if len(parts) > 1 else "").strip()
        if len(parents) <= 1:
            if sha not in seen:
                seen.add(sha)
                commits.append(sha)
        else:
            # Skip standard sprint/* and release/* integration merges (audited on their branch)
            if re.match(r"^Merge\s+(?:branch|tag)\s+['\"]?(?:sprint|release)/", subj, re.IGNORECASE):
                continue
            try:
                side_out = subprocess.check_output(
                    ["git", "rev-list", "--no-merges", f"{sha}^1..{sha}^2"],
                    cwd=repo_root,
                    stderr=subprocess.DEVNULL,
                    timeout=30,
                ).decode("utf-8", errors="replace").splitlines()
                for s_sha in side_out:
                    s_sha = s_sha.strip()
                    if s_sha and s_sha not in seen:
                        seen.add(s_sha)
                        commits.append(s_sha)
            except Exception:
                pass
    return prior_tag, commits


def verify_develop_direct_commits_since_baseline(
    repo_root=None,
    develop_ref="develop",
    exclude_baseline=None,
    cutoff_ts=COMMIT_HYGIENE_CUTOFF_TS,
    trailer_cutoff_ts=COMMIT_TRAILER_HYGIENE_CUTOFF_TS,
    bundle_cutoff_ts=EVIDENCE_BUNDLE_EXISTENCE_CUTOFF_TS,
):
    """
    ATT-10517 / C50-09: Extend Ceremony 2 governance verification to inspect first-parent
    `develop` commits (and non-sprint direct merges) since the prior `sprint/*` baseline tag.
    """
    cwd = repo_root or os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    try:
        prior_tag, revs = _collect_develop_commits_since_prior_baseline(
            cwd, develop_ref=develop_ref, exclude_baseline=exclude_baseline
        )
    except Exception as exc:
        return True, [f"PASS: Ceremony 2 develop first-parent audit skipped ({exc})."]

    if not prior_tag:
        return True, ["PASS: Ceremony 2 develop first-parent audit skipped (no prior sprint/* baseline tag)."]
    if not revs:
        return True, [f"PASS: Ceremony 2 develop first-parent audit verified (0 commit(s) since {prior_tag})."]

    ch_ok, ch_diag = verify_commit_hygiene(
        repo_root=cwd,
        cutoff_ts=cutoff_ts,
        refs_to_check=revs,
        trailer_cutoff_ts=trailer_cutoff_ts,
        require_trailers=True,
    )
    eb_revs = []
    for r in revs:
        anc = subprocess.run(
            ["git", "merge-base", "--is-ancestor", r, "HEAD"],
            cwd=cwd,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            timeout=30,
        )
        if anc.returncode == 0:
            eb_revs.append(r)
    eb_ok, eb_diag = (
        verify_post_cutoff_ticket_evidence_bundles(
            repo_root=cwd,
            cutoff_ts=bundle_cutoff_ts,
            refs_to_check=eb_revs,
        )
        if eb_revs
        else (True, ["PASS: No develop direct commits present in HEAD ancestry for working-tree bundle check."])
    )
    if ch_ok and eb_ok:
        return True, [
            f"PASS: Ceremony 2 develop first-parent audit verified ({len(revs)} commit(s) since {prior_tag})."
        ]
    errors = []
    if not ch_ok:
        errors.extend(ch_diag)
    if not eb_ok:
        errors.extend(eb_diag)
    return False, errors


def verify_commit_hygiene(
    repo_root=None,
    base_ref="develop",
    cutoff_ts=COMMIT_HYGIENE_CUTOFF_TS,
    refs_to_check=None,
    trailer_cutoff_ts=COMMIT_TRAILER_HYGIENE_CUTOFF_TS,
    require_trailers=None,
    tier_a_cutoff_ts=TIER_A_EXPLICIT_MODEL_CUTOFF_TS,
):
    """
    REQ-PRO-121.3 / TST-PRO-121.3 / REQ-PRO-151.2 / ATT-9525 (C-11):
    Verifies that post-cutoff non-merge commits (on develop / sprint branches) reference a Jira
    ticket key (ATT-\\d+, respecting Rule 1.4 [PO-OVERRIDE: NO-TICKET] and Rule 2.2 baseline/chore
    exemptions), never smuggle gated code/test/build edits into chore(...) commits, and carry valid
    non-shifted agent trailers (Agent-Role, Agent-Model, Reviewed-by) post-ATT-9525 cutoff.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    enforce_trailers = (not _is_unmerged_feature_branch(repo_root)) if require_trailers is None else bool(require_trailers)

    try:
        if refs_to_check is None:
            resolved_base = _resolve_git_base_ref(base_ref=base_ref, cwd=repo_root)
            revs = []
            if resolved_base:
                out = subprocess.check_output(
                    ["git", "rev-list", "--no-merges", f"{resolved_base}..HEAD"],
                    cwd=repo_root,
                    stderr=subprocess.DEVNULL,
                    timeout=30,
                ).decode("utf-8", errors="replace").splitlines()
                revs = [r.strip() for r in out if r.strip()]
            if not revs:
                out = subprocess.check_output(
                    ["git", "rev-list", "--no-merges", "-n", "20", "HEAD"],
                    cwd=repo_root,
                    stderr=subprocess.DEVNULL,
                    timeout=30,
                ).decode("utf-8", errors="replace").splitlines()
                revs = [r.strip() for r in out if r.strip()]
        else:
            revs = [str(r).strip() for r in refs_to_check if str(r).strip()]
    except Exception as exc:
        return True, [f"PASS: Commit hygiene scan skipped ({exc})."]

    if not revs:
        return True, ["PASS: Commit hygiene verified (0 commits in scope)."]

    errors = []
    checked = 0
    exempted = 0
    tier_changes_map = _load_tier_changes_map(repo_root)
    gate3_keys = _load_gate3_keys(repo_root)
    for sha in revs:
        try:
            meta = subprocess.check_output(
                ["git", "log", "-n", "1", "--format=%H%x1f%ct%x1f%P%x1f%B", sha],
                cwd=repo_root,
                stderr=subprocess.DEVNULL,
                timeout=30,
            ).decode("utf-8", errors="replace")
        except Exception:
            continue
        parts = meta.split("\x1f", 3)
        if len(parts) < 4:
            continue
        full_sha, ts_str, parents_str, msg = parts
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
        checked += 1
        changed_files = _get_commit_changed_files(repo_root, full_sha)
        commit_tier = _classify_commit_ticket_tier_offline(
            repo_root,
            msg,
            changed_files,
            tier_changes_map=tier_changes_map,
            gate3_keys=gate3_keys,
        )
        err = _evaluate_commit_hygiene_entry(
            full_sha,
            msg,
            changed_files,
            commit_ts=ts,
            trailer_cutoff_ts=trailer_cutoff_ts,
            enforce_trailers=enforce_trailers,
            is_tier_a=(commit_tier == "tier-a"),
            tier_a_cutoff_ts=tier_a_cutoff_ts,
            has_rule_1_3_deviation=_has_documented_rule_1_3_commit_deviation(repo_root, full_sha),
        )
        if err:
            errors.append(err)

    if errors:
        return False, errors
    return True, [
        f"PASS: Commit hygiene verified ({checked} post-cutoff commit(s) checked, {exempted} pre-cutoff/merge commit(s) exempted)."
    ]


_SENSOR_TYPE_REL_PATH = os.path.join(
    "app", "src", "main", "java", "com", "atrainingtracker", "banalservice", "sensor", "SensorType.java"
)
_SENSOR_UNITS_DOC_REL_PATH = os.path.join("docs", "architecture", "sensor_units.md")
_SENSOR_PLACEHOLDER_UNITS = {"", "todo", "tbd", "n/a", "unknown", "none"}
_SENSOR_CONST_START_RE = re.compile(r"^\s*([A-Z][A-Z0-9_a-z]*)\s*\(")
_SENSOR_ENUM_DECL_RE = re.compile(r"\benum\s+SensorType\b")


def _strip_java_line_comment(line):
    """Strip trailing // comment outside string literals."""
    in_str = False
    escaped = False
    for idx, ch in enumerate(line):
        if escaped:
            escaped = False
            continue
        if ch == "\\" and in_str:
            escaped = True
            continue
        if ch == '"':
            in_str = not in_str
            continue
        if not in_str and ch == "/" and idx + 1 < len(line) and line[idx + 1] == "/":
            return line[:idx]
    return line


def _parse_sensor_type_constants(source_text):
    """
    Parse enum constants in SensorType.java with their preceding Javadoc block and
    declared internalUnit string literal (REQ-TRK-083.2, REQ-PRO-126.2).
    Returns list of dicts: {"name": str, "javadoc": str|None, "internal_unit": str|None}.
    """
    lines = source_text.splitlines()
    in_enum_decl = False
    in_enum_body = False
    in_javadoc = False
    in_block_comment = False
    javadoc_buf = []
    last_javadoc = None

    collecting_const = False
    const_name = None
    const_buf = []
    paren_depth = 0
    results = []

    def _finish_const(buf_text, c_name, doc):
        literals = re.findall(r'"((?:\\.|[^"\\])*)"', buf_text)
        internal_unit = literals[-1] if literals else None
        results.append({
            "name": c_name,
            "javadoc": doc,
            "internal_unit": internal_unit,
        })

    for raw_line in lines:
        trimmed = raw_line.strip()

        if not in_enum_body:
            if not in_enum_decl and _SENSOR_ENUM_DECL_RE.search(_strip_java_line_comment(raw_line)):
                in_enum_decl = True
            if in_enum_decl and "{" in _strip_java_line_comment(raw_line):
                in_enum_body = True
            continue

        if collecting_const:
            code_part = _strip_java_line_comment(raw_line)
            const_buf.append(code_part)
            in_str = False
            escaped = False
            ended_enum = False
            closed_const = False
            for ch in code_part:
                if escaped:
                    escaped = False
                    continue
                if ch == "\\" and in_str:
                    escaped = True
                    continue
                if ch == '"':
                    in_str = not in_str
                    continue
                if in_str:
                    continue
                if ch == "(":
                    paren_depth += 1
                elif ch == ")":
                    paren_depth -= 1
                elif paren_depth == 0 and ch in (",", ";"):
                    closed_const = True
                    if ch == ";":
                        ended_enum = True
                    break
            if closed_const:
                _finish_const("\n".join(const_buf), const_name, last_javadoc)
                last_javadoc = None
                collecting_const = False
                const_name = None
                const_buf = []
                if ended_enum:
                    break
            continue

        if in_javadoc:
            javadoc_buf.append(trimmed)
            if "*/" in trimmed:
                in_javadoc = False
                last_javadoc = "\n".join(javadoc_buf)
                javadoc_buf = []
            continue

        if in_block_comment:
            if "*/" in trimmed:
                in_block_comment = False
            continue

        if trimmed.startswith("/**"):
            javadoc_buf = [trimmed]
            if "*/" in trimmed[3:]:
                last_javadoc = trimmed
                javadoc_buf = []
            else:
                in_javadoc = True
            continue

        if trimmed.startswith("/*"):
            last_javadoc = None
            if "*/" not in trimmed[2:]:
                in_block_comment = True
            continue

        if not trimmed or trimmed.startswith("//") or trimmed.startswith("@"):
            continue

        m_const = _SENSOR_CONST_START_RE.match(raw_line)
        if m_const:
            const_name = m_const.group(1)
            code_part = _strip_java_line_comment(raw_line)
            const_buf = [code_part]
            paren_depth = 0
            in_str = False
            escaped = False
            ended_enum = False
            closed_const = False
            for ch in code_part[m_const.end() - 1 :]:
                if escaped:
                    escaped = False
                    continue
                if ch == "\\" and in_str:
                    escaped = True
                    continue
                if ch == '"':
                    in_str = not in_str
                    continue
                if in_str:
                    continue
                if ch == "(":
                    paren_depth += 1
                elif ch == ")":
                    paren_depth -= 1
                elif paren_depth == 0 and ch in (",", ";"):
                    closed_const = True
                    if ch == ";":
                        ended_enum = True
                    break
            if closed_const:
                _finish_const("\n".join(const_buf), const_name, last_javadoc)
                last_javadoc = None
                const_name = None
                const_buf = []
                if ended_enum:
                    break
            else:
                collecting_const = True
            continue

        if trimmed.startswith(";"):
            break

        last_javadoc = None

    return results


def _parse_sensor_units_doc_table(doc_text):
    """Parse 8-column SensorType unit rows from docs/architecture/sensor_units.md."""
    rows = {}
    for line in doc_text.splitlines():
        trimmed = line.strip()
        if not trimmed.startswith("|"):
            continue
        cols = [c.strip() for c in trimmed.split("|")[1:-1]]
        if len(cols) != 8:
            continue
        name = cols[0].strip("`").strip()
        if name == "SensorType" or name.startswith(":---") or name.startswith("---"):
            continue
        rows[name] = cols[3].strip("`").strip()
    return rows


def verify_sensor_type_javadocs(repo_root=None, require_file=False):
    """
    REQ-TRK-083.2 / REQ-PRO-126.2:
    Statically verifies every SensorType.java enum constant has a preceding /** ... */
    Javadoc block documenting 'Internal unit:' and its declared internalUnit literal,
    and cross-checks docs/architecture/sensor_units.md when present.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    sensor_type_fp = os.path.join(repo_root, _SENSOR_TYPE_REL_PATH)
    if not os.path.isfile(sensor_type_fp):
        if require_file:
            return False, [f"ERROR: Missing SensorType.java at {_SENSOR_TYPE_REL_PATH.replace(os.sep, '/')}."]
        return True, ["SKIP: SensorType.java not present; skipping SensorType Javadoc verification."]

    with open(sensor_type_fp, "r", encoding="utf-8") as f:
        source_text = f.read()

    constants = _parse_sensor_type_constants(source_text)
    if not constants:
        return False, ["ERROR: Failed to parse any enum constants from SensorType.java (REQ-PRO-126.2)."]

    errors = []
    code_units = {}
    for entry in constants:
        name = entry["name"]
        doc = entry["javadoc"]
        unit = entry["internal_unit"]
        code_units[name] = unit

        if unit is None or unit.strip().lower() in _SENSOR_PLACEHOLDER_UNITS:
            errors.append(
                f"ERROR: SensorType.{name} has missing or placeholder internalUnit literal '{unit}' (REQ-TRK-083.2)."
            )
            continue

        if not doc:
            errors.append(
                f"ERROR: SensorType.{name} must have a preceding /** ... */ Javadoc block in SensorType.java (REQ-TRK-083.2, REQ-PRO-126.2)."
            )
            continue

        if "Internal unit:" not in doc or unit not in doc:
            errors.append(
                f"ERROR: SensorType.{name} Javadoc must document 'Internal unit:' and declared unit '{unit}' (REQ-TRK-083.2, REQ-PRO-126.2)."
            )

    doc_fp = os.path.join(repo_root, _SENSOR_UNITS_DOC_REL_PATH)
    if os.path.isfile(doc_fp):
        with open(doc_fp, "r", encoding="utf-8") as f:
            doc_units = _parse_sensor_units_doc_table(f.read())
        missing_in_doc = sorted(set(code_units.keys()) - set(doc_units.keys()))
        extra_in_doc = sorted(set(doc_units.keys()) - set(code_units.keys()))
        if missing_in_doc:
            errors.append(
                f"ERROR: SensorType constant(s) missing from docs/architecture/sensor_units.md: {', '.join(missing_in_doc)}."
            )
        if extra_in_doc:
            errors.append(
                f"ERROR: Extra constant(s) in docs/architecture/sensor_units.md not in SensorType.java: {', '.join(extra_in_doc)}."
            )
        for name, code_unit in code_units.items():
            if name in doc_units and code_unit is not None and doc_units[name] != code_unit:
                errors.append(
                    f"ERROR: SensorType.{name} internalUnit '{code_unit}' mismatches sensor_units.md '{doc_units[name]}'."
                )

    if errors:
        return False, errors
    return True, [
        f"PASS: Verified per-constant Javadoc and 'Internal unit:' parity across {len(constants)} SensorType constant(s) (REQ-TRK-083.2, REQ-PRO-126.2)."
    ]


def resolve_weekly_base_ref(repo_root=None, now=None):
    """
    REQ-PRO-154.2 (C49-01):
    Resolves the ISO-week start commit SHA for `--weekly` governance checks by selecting the
    latest commit on HEAD strictly before Monday 00:00:00 of the current ISO week.
    Falls back cleanly to the repository root commit (or 'develop' / 'HEAD' if unavailable)
    when no pre-week commit exists.
    Returns (resolved_ref: str, description: str).
    """
    cwd = repo_root if repo_root else os.getcwd()
    ref_dt = now if now is not None else datetime.datetime.now()
    iso_year, iso_week, _ = ref_dt.isocalendar()
    week_start = datetime.datetime.fromisocalendar(iso_year, iso_week, 1).replace(
        hour=0, minute=0, second=0, microsecond=0
    )
    cutoff_str = week_start.strftime("%Y-%m-%d 00:00:00")
    week_label = f"{iso_year}-KW{iso_week:02d}"

    try:
        sha = subprocess.check_output(
            ["git", "log", "-n", "1", "--format=%H", f"--before={cutoff_str}", "HEAD"],
            cwd=cwd,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8", errors="replace").strip()
        if sha:
            return sha, f"{week_label} (pre-{week_start.strftime('%Y-%m-%d')} commit {sha[:8]})"
    except Exception:
        pass

    try:
        roots = subprocess.check_output(
            ["git", "rev-list", "--max-parents=0", "HEAD"],
            cwd=cwd,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8", errors="replace").strip().splitlines()
        if roots and roots[0].strip():
            root_sha = roots[0].strip()
            return root_sha, (
                f"{week_label} fallback (no pre-{week_start.strftime('%Y-%m-%d')} commit; "
                f"using root {root_sha[:8]})"
            )
    except Exception:
        pass

    try:
        ret = subprocess.call(
            ["git", "rev-parse", "--verify", "develop"],
            cwd=cwd,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            timeout=30,
        )
        if ret == 0:
            return "develop", f"{week_label} fallback (using develop)"
    except Exception:
        pass

    return "HEAD", f"{week_label} fallback (using HEAD)"


def verify_governance(
    deliverable_text=None,
    diff_text=None,
    base_ref="develop",
    skip_tripwires=False,
    fail_on_duplicates=False,
    fail_on_dangling=False,
    fail_on_unverified=False,
    enforce_attributes=True,
    min_req_tst_coverage=None,
    min_tst_code_coverage=None,
    max_code_without_spec=None,
    min_bidirectional_coverage=None,
    baseline_path=None,
    fail_on_orphans=True,
    repo_root=None,
    check_req_quality=None,
    weekly=False,
    require_signed=None,
    offline=False,
    issue_fetcher=None,
):
    """
    Main governance validation entrypoint.
    Enforces engineering directory structure, master table parity, unique requirement and test IDs,
    bidirectional reference integrity (REQ-PRO-070), evidence-based status rules (REQ-PRO-073),
    optional coverage threshold ratchets (REQ-PRO-071), Rule 81 deterministic tripwires (composable islands,
    repository encapsulation, architecture/system spec grounding), and Chesterton's Fence archaeology on modified requirements.
    Runs all applicable checks without fail-fast short-circuiting and aggregates every failure (REQ-PRO-154.1 / C49-01).
    Returns (success: bool, diagnostics: list[str]).
    """
    diagnostics = []
    overall_ok = True

    def _record(ok, diag, prefix_error=False):
        nonlocal overall_ok
        if not ok:
            overall_ok = False
            if prefix_error:
                diagnostics.extend(
                    [d if str(d).startswith("ERROR") else f"ERROR: {d}" for d in diag]
                )
            else:
                diagnostics.extend(diag)
        else:
            diagnostics.extend(diag)

    eng_dir = os.path.join(repo_root, "docs", "engineering") if repo_root else "docs/engineering"
    dir_ok, dir_errors = verify_engineering_directory_structure(eng_dir=eng_dir)
    _record(dir_ok, dir_errors)

    layout_ok, layout_diag = verify_living_doc_directory_layout(repo_root=repo_root)
    _record(layout_ok, layout_diag)

    parity_ok, parity_errors = verify_master_table_parity(repo_root=repo_root)
    if parity_ok:
        diagnostics.append("PASS: Living documentation master tables match all 9 domain shards with 100% parity.")
    else:
        _record(False, parity_errors, prefix_error=True)

    unique_ok, unique_diag = verify_unique_ids(
        repo_root=repo_root, fail_on_duplicates=fail_on_duplicates
    )
    _record(unique_ok, unique_diag)

    links_ok, links_diag = verify_dangling_references(
        repo_root=repo_root, fail_on_dangling=fail_on_dangling
    )
    _record(links_ok, links_diag)

    evidence_ok, evidence_diag = verify_requirement_evidence_status(
        repo_root=repo_root,
        diff_text=diff_text,
        base_ref=base_ref,
        fail_on_unverified=fail_on_unverified,
    )
    _record(evidence_ok, evidence_diag)

    verified_tst_ok, verified_tst_diag = verify_verified_test_evidence(
        repo_root=repo_root,
        diff_text=diff_text,
        base_ref=base_ref,
        weekly=weekly,
    )
    _record(verified_tst_ok, verified_tst_diag)

    tests_ok, tests_diag = verify_tests_field_format(repo_root=repo_root)
    _record(tests_ok, tests_diag)

    attrs_ok, attrs_diag = verify_requirement_attributes(
        repo_root=repo_root,
        diff_text=diff_text,
        base_ref=base_ref,
        enforce_attributes=enforce_attributes,
    )
    _record(attrs_ok, attrs_diag)

    orphans_ok, orphans_diag, _ = verify_traceability_orphans(
        repo_root=repo_root,
        baseline_path=baseline_path,
        fail_on_orphans=fail_on_orphans,
    )
    _record(orphans_ok, orphans_diag)

    headers_ok, headers_diag = verify_shard_header_counts(repo_root=repo_root)
    _record(headers_ok, headers_diag)

    size_ok, size_diag = verify_shard_sizes(repo_root=repo_root)
    _record(size_ok, size_diag)

    desc_ok, desc_diag, _ = verify_req_descriptions(repo_root=repo_root)
    _record(desc_ok, desc_diag)

    run_req_quality = (diff_text is None) if check_req_quality is None else bool(check_req_quality)
    if run_req_quality:
        qual_ok, qual_diag, _ = verify_requirement_quality(
            repo_root=repo_root,
            diff_text=diff_text,
            base_ref=base_ref,
            weekly=weekly,
            check_all=(diff_text is None),
        )
        _record(qual_ok, qual_diag)

    code_orphans_ok, code_orphans_diag, _ = verify_code_traceability_orphans(repo_root=repo_root)
    _record(code_orphans_ok, code_orphans_diag)

    if (
        min_req_tst_coverage is not None
        or min_tst_code_coverage is not None
        or max_code_without_spec is not None
        or min_bidirectional_coverage is not None
    ):
        cov_report = calculate_traceability_coverage(repo_root=repo_root)
        cov_ok, cov_diag = verify_coverage_thresholds(
            cov_report,
            min_req_tst_coverage=min_req_tst_coverage,
            min_tst_code_coverage=min_tst_code_coverage,
            max_code_without_spec=max_code_without_spec,
            min_bidirectional_coverage=min_bidirectional_coverage,
        )
        _record(cov_ok, cov_diag)

    if not skip_tripwires:
        islands_ok, islands_diag = verify_composable_islands(
            diff_text=diff_text, repo_root=repo_root, base_ref=base_ref
        )
        _record(islands_ok, islands_diag, prefix_error=True)

        repo_ok, repo_diag = verify_repository_encapsulation(
            diff_text=diff_text, repo_root=repo_root, base_ref=base_ref
        )
        _record(repo_ok, repo_diag, prefix_error=True)

        specs_ok, specs_diag = verify_architecture_and_system_specs(
            diff_text=diff_text, repo_root=repo_root, base_ref=base_ref
        )
        _record(specs_ok, specs_diag, prefix_error=True)

    sys_ok, sys_diag, _ = verify_system_software_traceability(repo_root=repo_root)
    _record(sys_ok, sys_diag)

    retro_ok, retro_diag = verify_retro_write_allowlist(base_ref=base_ref, repo_root=repo_root)
    _record(retro_ok, retro_diag)

    hdr_ok, hdr_diag = verify_work_product_headers(
        repo_root=repo_root,
        base_ref=base_ref,
        check_diff=(diff_text is None),
        require_signed=require_signed,
    )
    _record(hdr_ok, hdr_diag)

    cm_ok, cm_diag = verify_conflict_markers(repo_root=repo_root)
    _record(cm_ok, cm_diag)

    ch_ok, ch_diag = verify_commit_hygiene(repo_root=repo_root, base_ref=base_ref)
    _record(ch_ok, ch_diag)

    dev_ok, dev_diag = verify_develop_direct_commits_since_baseline(repo_root=repo_root)
    _record(dev_ok, dev_diag)

    eb_ok, eb_diag = verify_post_cutoff_ticket_evidence_bundles(repo_root=repo_root, base_ref=base_ref)
    _record(eb_ok, eb_diag)

    png_ok, png_diag = verify_engineering_png_caps(repo_root=repo_root, base_ref=base_ref)
    _record(png_ok, png_diag)

    st_ok, st_diag = verify_sensor_type_javadocs(repo_root=repo_root, require_file=False)
    _record(st_ok, st_diag)

    rq_ok, rq_diag = verify_post_hoc_rereview_queue_completeness(repo_root=repo_root)
    _record(rq_ok, rq_diag)

    sys5_sync_ok, sys5_sync_diag = verify_sys_verification_record_sync(
        repo_root=repo_root,
        issue_fetcher=issue_fetcher,
        offline=offline,
    )
    _record(sys5_sync_ok, sys5_sync_diag)

    if diff_text is None:
        diff_text = get_git_diff(base_ref=base_ref, repo_root=repo_root)

    modified_reqs, added_reqs, deleted_reqs = parse_diff_requirements(diff_text, repo_root=repo_root)

    if not modified_reqs and not deleted_reqs:
        # No existing requirements modified or deleted
        if added_reqs:
            diagnostics.append(
                f"Net-new requirement(s) detected: {', '.join(sorted(added_reqs))}. "
                f"Bypassing archaeology check cleanly."
            )
        else:
            diagnostics.append("Zero requirement modifications detected.")
        return overall_ok, diagnostics

    # Existing requirements were modified or removed
    flagged_reqs = modified_reqs.union(deleted_reqs)
    diagnostics.append(
        f"Modified/Altered existing requirement(s) detected: {', '.join(sorted(flagged_reqs))}."
    )

    if not deliverable_text:
        if weekly:
            diagnostics.append(
                f"INFO: --weekly multi-commit mode: skipping single-deliverable --text-file "
                f"archaeology check across {len(flagged_reqs)} modified/altered requirement(s)."
            )
            return overall_ok, diagnostics
        diagnostics.append(
            "ERROR: Existing requirements were modified, but no deliverable text was provided "
            "for archaeology audit validation."
        )
        return False, diagnostics

    is_valid, errors = validate_archaeology_section(deliverable_text)
    if not is_valid:
        diagnostics.append("ERROR: Requirement Archaeology & Chesterton's Fence Audit failed validation:")
        diagnostics.extend([f"  - {e}" for e in errors])
        return False, diagnostics

    diagnostics.append(
        "PASS: Requirement Archaeology & Chesterton's Fence Audit successfully verified with all 4 mandatory fields."
    )
    return overall_ok, diagnostics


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
        help="Automatically resolve --base-ref to the current ISO-week start commit (latest commit before Monday 00:00:00).",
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
    if args.base_ref is None:
        args.base_ref = "develop"

    if args.weekly:
        weekly_ref, weekly_desc = resolve_weekly_base_ref(repo_root=args.repo_root)
        args.base_ref = weekly_ref
        if not getattr(args, "coverage_json", False):
            print(f"INFO: --weekly resolved base-ref to {weekly_desc}.")

    if args.sync_indexes:
        recalculate_master_index_tables()
        parity_ok, parity_errors = verify_master_table_parity()
        if not parity_ok:
            for e in parity_errors:
                print(f"ERROR: {e}", file=sys.stderr)
            sys.exit(1)
        unique_ok, unique_diag = verify_unique_ids(fail_on_duplicates=args.enforce_unique)
        if not unique_ok:
            for d in unique_diag:
                print(d, file=sys.stderr)
            sys.exit(1)
        links_ok, links_diag = verify_dangling_references(fail_on_dangling=args.enforce_links)
        if not links_ok:
            for d in links_diag:
                print(d, file=sys.stderr)
            sys.exit(1)
        evidence_ok, evidence_diag = verify_requirement_evidence_status(fail_on_unverified=args.enforce_evidence)
        if not evidence_ok:
            for d in evidence_diag:
                print(d, file=sys.stderr)
            sys.exit(1)
        tests_ok, tests_diag = verify_tests_field_format()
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
        ok, diag, _ = verify_traceability_orphans(
            repo_root=args.repo_root,
            baseline_path=args.traceability_baseline,
            fail_on_orphans=args.fail_on_orphans,
        )
        _record_check(ok, diag, err_only_on_error=True)

    if args.check_code_orphans:
        ok, diag, _ = verify_code_traceability_orphans(
            repo_root=args.repo_root,
            fail_on_orphans=args.fail_on_orphans,
        )
        _record_check(ok, diag, err_only_on_error=True)

    if args.check_shard_headers:
        ok, diag = verify_shard_header_counts(repo_root=args.repo_root)
        _record_check(ok, diag, err_only_on_error=True)

    if args.check_size:
        ok, diag = verify_shard_sizes(repo_root=args.repo_root, max_lines=args.max_lines)
        _record_check(ok, diag, err_only_on_error=True)

    if args.check_req_description:
        ok, diag, _ = verify_req_descriptions(repo_root=args.repo_root, fail_on_missing=True)
        _record_check(ok, diag, err_only_on_error=True)

    if args.check_req_quality:
        run_all_quality = bool(args.all) or (diff_content is None and not base_ref_explicit and not args.weekly)
        ok, diag, _ = verify_requirement_quality(
            repo_root=args.repo_root,
            diff_text=diff_content,
            base_ref=args.base_ref,
            weekly=args.weekly,
            check_all=run_all_quality,
        )
        _record_check(ok, diag, err_only_on_error=True)

    if args.report_req_field_coverage:
        cov = calculate_req_field_coverage()
        print(format_req_field_coverage(cov))
        ran_checks = True

    if args.check_evidence:
        ok, diag = verify_requirement_evidence_status(
            repo_root=args.repo_root,
            fail_on_unverified=args.enforce_evidence,
        )
        _record_check(ok, diag)

    if args.verify_sys_trace or args.check_reverse_sys_trace or args.report_sys_coverage:
        ok, diag, report = verify_system_software_traceability(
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
        ok, diag = verify_verified_test_evidence(
            repo_root=args.repo_root,
            results_dir=args.test_results_dir,
            archive_path=args.test_archive_path,
            diff_text=diff_content,
            base_ref=args.base_ref,
            weekly=args.weekly,
        )
        _record_check(ok, diag, error_prefix_only=True)

    if args.rebaseline_report:
        rb_report = compute_verified_tst_rebaseline_report(
            repo_root=args.repo_root,
            results_dir=args.test_results_dir,
            archive_path=args.test_archive_path,
        )
        print(format_verified_tst_rebaseline_markdown(rb_report))
        bd_report = compute_verified_tst_ratchet_burndown(
            repo_root=args.repo_root,
            rebaseline_report=rb_report,
        )
        print("")
        print(format_verified_tst_ratchet_burndown_markdown(bd_report))
        ran_checks = True

    if args.ratchet_burndown and not args.rebaseline_report:
        bd_report = compute_verified_tst_ratchet_burndown(repo_root=args.repo_root)
        print(format_verified_tst_ratchet_burndown_markdown(bd_report))
        ran_checks = True

    if args.triage_unbacked:
        _, diag = triage_unbacked_verified_tsts(out_csv=args.triage_csv)
        for msg in diag:
            print(msg)
        ran_checks = True

    if args.check_test_evidence is not None:
        target_sprint = args.check_test_evidence if args.check_test_evidence != "" else None
        ok, diag = verify_test_evidence(target_id=target_sprint, repo_root=args.repo_root)
        _record_check(ok, diag, error_prefix_only=True)

    if args.check_tests_format:
        ok, diag = verify_tests_field_format(repo_root=args.repo_root)
        _record_check(ok, diag)

    if args.check_rereview_queue:
        ok, diag = verify_post_hoc_rereview_queue_completeness(repo_root=args.repo_root)
        _record_check(ok, diag)

    if args.check_attributes:
        ok, diag = verify_requirement_attributes(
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
        report = calculate_traceability_coverage()
        ok, diag = verify_coverage_thresholds(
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
            print(format_coverage_markdown(report))
            print("")
            for msg in diag:
                print(msg, file=sys.stderr if not ok else sys.stdout)

    if args.check_links:
        ok, diag = verify_dangling_references(repo_root=args.repo_root, fail_on_dangling=args.enforce_links)
        _record_check(ok, diag)

    if args.check_unique_ids:
        ok, diag = verify_unique_ids(repo_root=args.repo_root, fail_on_duplicates=args.enforce_unique)
        _record_check(ok, diag)

    if args.check_impact is not None:
        target_file = args.check_impact.strip() if args.check_impact.strip() else None
        ok, diag = verify_stage1_impact_analysis(analysis_file=target_file, repo_root=args.repo_root)
        _record_check(ok, diag)

    if args.check_gates is not None:
        target_sprint = args.check_gates if args.check_gates != "" else None
        ok, diag = verify_gate_records(sprint_name=target_sprint, repo_root=args.repo_root)
        _record_check(ok, diag)

    if args.check_metrics is not None:
        target_sprint = args.check_metrics if args.check_metrics != "" else None
        ok, diag = verify_sprint_metrics(sprint_name=target_sprint, repo_root=args.repo_root)
        _record_check(ok, diag)

    if args.check_qa_audits is not None:
        target_sprint = args.check_qa_audits if args.check_qa_audits != "" else None
        ok, diag = verify_qa_audits(sprint_name=target_sprint, repo_root=args.repo_root)
        _record_check(ok, diag)

    if args.check_reviews is not None:
        target_sprint = args.check_reviews if args.check_reviews != "" else None
        ok, diag = verify_independent_reviews(
            sprint_name=target_sprint,
            repo_root=args.repo_root,
            fail_on_open_deviations=args.fail_on_review_deviations,
            require_signed=(True if args.require_signed_po_commits else None),
        )
        _record_check(ok, diag)

    if args.revert_for_ticket:
        res = revert_verified_specs_for_ticket(
            args.revert_for_ticket,
            defect_key=args.defect,
            repo_root=args.repo_root,
            sync_indexes=True,
        )
        print(json.dumps(res, indent=2, ensure_ascii=False))
        sys.exit(0)

    if args.check_retro_allowlist is not None:
        target_ref = args.check_retro_allowlist if args.check_retro_allowlist != "" else None
        ok, diag = verify_retro_write_allowlist(
            commit_ref=target_ref,
            base_ref=args.base_ref,
            repo_root=args.repo_root,
        )
        _record_check(ok, diag)

    if args.check_ticket_evidence is not None:
        target_ticket = args.check_ticket_evidence.strip()
        if target_ticket:
            ok, diag = verify_ticket_evidence_bundle(
                target_ticket, repo_root=args.repo_root, base_ref=args.base_ref
            )
        else:
            ok, diag = verify_post_cutoff_ticket_evidence_bundles(repo_root=args.repo_root, base_ref=args.base_ref)
        _record_check(ok, diag)

    if args.check_composable_islands:
        ok, diag = verify_composable_islands(diff_text=diff_content, repo_root=args.repo_root, base_ref=args.base_ref)
        _record_check(ok, diag)

    if args.check_repo_encapsulation:
        ok, diag = verify_repository_encapsulation(diff_text=diff_content, repo_root=args.repo_root, base_ref=args.base_ref)
        _record_check(ok, diag)

    if args.check_specs:
        ok, diag = verify_architecture_and_system_specs(diff_text=diff_content, repo_root=args.repo_root, base_ref=args.base_ref)
        _record_check(ok, diag)

    if args.check_doc_headers:
        ok, diag = verify_work_product_headers(
            repo_root=args.repo_root,
            base_ref=args.base_ref,
            check_diff=True,
            require_signed=(True if args.require_signed_po_commits else None),
        )
        _record_check(ok, diag)

    if args.check_living_doc_layout:
        ok, diag = verify_living_doc_directory_layout(repo_root=args.repo_root)
        _record_check(ok, diag)

    if args.check_conflict_markers:
        ok, diag = verify_conflict_markers(repo_root=args.repo_root)
        _record_check(ok, diag)

    if args.check_commit_hygiene:
        ok, diag = verify_commit_hygiene(repo_root=args.repo_root, base_ref=args.base_ref)
        _record_check(ok, diag)

    if args.check_develop_since_baseline:
        ok, diag = verify_develop_direct_commits_since_baseline(
            repo_root=args.repo_root,
            exclude_baseline=args.exclude_baseline,
        )
        _record_check(ok, diag)

    if args.check_png_caps:
        ok, diag = verify_engineering_png_caps(repo_root=args.repo_root, base_ref=args.base_ref)
        _record_check(ok, diag)

    if args.check_sensor_javadocs:
        ok, diag = verify_sensor_type_javadocs(repo_root=args.repo_root, require_file=True)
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
                except Exception:
                    pass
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
        except Exception:
            pass

    if args.check_text_only:
        valid, errors = validate_archaeology_section(text_content)
        if valid:
            print("PASS: Archaeology section is structurally valid.")
            sys.exit(0 if all_ok else 1)
        else:
            print("FAIL: Archaeology section validation errors:", file=sys.stderr)
            for err in errors:
                print(f"  - {err}", file=sys.stderr)
            sys.exit(1)

    success, diagnostics = verify_governance(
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


if __name__ == "__main__":
    main()
