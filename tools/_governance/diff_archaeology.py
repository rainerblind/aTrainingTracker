"""Modularized governance subsystem `diff_archaeology` behind `tools/verify_requirement_governance.py`."""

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
                except Exception as _exc:
                    _log_swallowed_exception("diff_archaeology.get_git_diff:50", _exc)
            if best_sb:
                base_ref = best_sb
        except Exception as _exc:
            _log_swallowed_exception("diff_archaeology.get_git_diff:54", _exc)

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
    except Exception as _exc:
        _log_swallowed_exception("diff_archaeology.get_git_diff:67", _exc)

    # Fallback to direct diff with base_ref
    try:
        cmd = ["git", "diff", f"{base_ref}", "--"] + target_paths
        diff = subprocess.check_output(cmd, **git_kwargs, timeout=30).decode("utf-8")
        if diff.strip():
            return diff
    except Exception as _exc:
        _log_swallowed_exception("diff_archaeology.get_git_diff:76", _exc)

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

    header_match = gov.HEADER_PATTERN.search(text)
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

    for field in gov.MANDATORY_FIELDS:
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
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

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


_ISO_WEEK_RE = re.compile(r"^(\d{4})-KW(\d{2})\Z")


def parse_iso_week(week_str):
    """
    REQ-PRO-198.2 (ATT-11005 / G52-01):
    Parses and validates a canonical ISO week label in `YYYY-KWww` format (e.g. `2026-KW52`).
    Rejects non-strings, trailing newlines (`\\Z`), and non-existent ISO weeks (e.g. `2025-KW53`,
    `2026-KW00`, `2026-KW54`) via `datetime.date.fromisocalendar(year, week, 1)`.
    Returns `(iso_year: int, iso_week: int)`.
    """
    if not isinstance(week_str, str):
        raise ValueError(
            f"Invalid ISO week '{week_str}'; expected string in YYYY-KWww format (e.g. 2026-KW52)."
        )
    m = _ISO_WEEK_RE.match(week_str)
    if not m:
        raise ValueError(
            f"Invalid ISO week '{week_str}'; expected YYYY-KWww (e.g. 2026-KW52)."
        )
    iso_year, iso_week = int(m.group(1)), int(m.group(2))
    try:
        datetime.date.fromisocalendar(iso_year, iso_week, 1)
    except ValueError as exc:
        raise ValueError(
            f"Invalid ISO week '{week_str}': {exc} (expected valid YYYY-KWww)."
        ) from exc
    return iso_year, iso_week


def resolve_weekly_base_ref(repo_root=None, now=None, week=None):
    """
    REQ-PRO-154.2 (C49-01) / REQ-PRO-198.2-.3 (ATT-11005 / G52-01):
    Resolves the ISO-week start commit SHA for `--weekly` / `--week` governance checks by selecting
    the latest commit on HEAD strictly before Monday 00:00:00 of the target ISO week.
    - When `week` (`YYYY-KWww`) is provided, resolves that exact ISO week without Monday lookback.
    - When `week` is None and `now` (or current time) falls within the first 24 hours of a new ISO
      week (Monday 00:00:00 through 23:59:59.999999), shifts back 7 days to the completed prior ISO week.
    - Preserves naive local vs tz-aware UTC/offset cutoffs and uses `-1s` (Sunday 23:59:59) so
      `git log --before=` is strictly `< Monday 00:00:00`.
    Falls back cleanly to the repository root commit (or 'develop' / 'HEAD' if unavailable).
    Returns (resolved_ref: str, description: str).
    """
    cwd = repo_root if repo_root else os.getcwd()
    lookback_applied = False
    if week is not None:
        iso_year, iso_week = parse_iso_week(week)
        tzinfo = now.tzinfo if now is not None else None
        week_start = datetime.datetime.fromisocalendar(iso_year, iso_week, 1).replace(
            hour=0, minute=0, second=0, microsecond=0, tzinfo=tzinfo
        )
    else:
        ref_dt = now if now is not None else datetime.datetime.now()
        cur_year, cur_week, _ = ref_dt.isocalendar()
        cur_week_start = datetime.datetime.fromisocalendar(cur_year, cur_week, 1).replace(
            hour=0, minute=0, second=0, microsecond=0, tzinfo=ref_dt.tzinfo
        )
        if datetime.timedelta(0) <= (ref_dt - cur_week_start) < datetime.timedelta(hours=24):
            week_start = cur_week_start - datetime.timedelta(days=7)
            iso_year, iso_week, _ = week_start.isocalendar()
            lookback_applied = True
        else:
            week_start = cur_week_start
            iso_year, iso_week = cur_year, cur_week

    cutoff_dt = week_start - datetime.timedelta(seconds=1)
    cutoff_str = (
        cutoff_dt.isoformat()
        if week_start.tzinfo is not None
        else cutoff_dt.strftime("%Y-%m-%d %H:%M:%S")
    )
    week_label = f"{iso_year}-KW{iso_week:02d}"
    lookback_tag = "Monday lookback; " if lookback_applied else ""

    try:
        sha = subprocess.check_output(
            ["git", "log", "-n", "1", "--format=%H", f"--before={cutoff_str}", "HEAD"],
            cwd=cwd,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8", errors="replace").strip()
        if sha:
            return sha, f"{week_label} ({lookback_tag}pre-{week_start.strftime('%Y-%m-%d')} commit {sha[:8]})"
    except Exception as _exc:
        _log_swallowed_exception("diff_archaeology.resolve_weekly_base_ref:876", _exc)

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
                f"{week_label} fallback ({lookback_tag}no pre-{week_start.strftime('%Y-%m-%d')} commit; "
                f"using root {root_sha[:8]})"
            )
    except Exception as _exc:
        _log_swallowed_exception("diff_archaeology.resolve_weekly_base_ref:892", _exc)

    try:
        ret = subprocess.call(
            ["git", "rev-parse", "--verify", "develop"],
            cwd=cwd,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            timeout=30,
        )
        if ret == 0:
            return "develop", f"{week_label} fallback ({lookback_tag}using develop)"
    except Exception as _exc:
        _log_swallowed_exception("diff_archaeology.resolve_weekly_base_ref:905", _exc)

    return "HEAD", f"{week_label} fallback ({lookback_tag}using HEAD)"


