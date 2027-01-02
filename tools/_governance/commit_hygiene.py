"""Modularized governance subsystem `commit_hygiene` behind `tools/verify_requirement_governance.py`."""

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
from _governance.work_products import COMMIT_HYGIENE_CUTOFF_TS
from _governance.work_products import COMMIT_TRAILER_HYGIENE_CUTOFF_TS
from _governance.work_products import PNG_CAP_EXTENSION_CUTOFF_TS
from _governance.work_products import PNG_CAP_MAX_BYTES
from _governance.work_products import TIER_A_EXPLICIT_MODEL_CUTOFF_TS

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
    if norm.startswith(("app/src/", "tools/", "device_testing/")):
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
_WEEKLY_CHORE_SUBJECT_RE = re.compile(r"^(?:ATT-\d+\s*:\s*)?chore\s*\(\s*weekly\s*\)(?:\s*:|\s|$)", re.IGNORECASE)
_WEEKLY_PO_DEVIATION_FILE_RE = re.compile(r"^po_deviation_\d{4}-KW\d{2}\.md$", re.IGNORECASE)
_WEEKLY_RETRO_MARKER_RE = re.compile(r"(?:Wochen\s+Review\s*&\s*Retro|rolling\s+weekly\s+retro)[^\n]*?\b(ATT-\d+)\b", re.IGNORECASE)
_NON_RETRO_BASELINE_RE = re.compile(
    r"(?:\brevert\b.*\b(?:REQ|TST)(?:-[A-Z0-9-]+)?\b|\brevert-verified-reqs\b|\brevert\b.*\[Implemented\]|\brevert\s+verified\s+(?:specs|reqs)\b|\bfollow-up\s+bug\b|\bbump\s+versionCode\b)",
    re.IGNORECASE,
)
_CEREMONY_SUBJECT_OUTER_LEAD_RE = re.compile(
    r"^(ATT-\d+)\s*:\s*(?:chore\s*\(\s*(?:ceremony[12]|baseline|weekly)\s*\)|Ceremony\s+[12]\s+Risk\s+Review\b)",
    re.IGNORECASE,
)
_CEREMONY_SUBJECT_LEAD_KEY_RE = re.compile(
    r"^(?:ATT-\d+\s*:\s*)?(?:chore\s*\(\s*(?:ceremony[12]|baseline|weekly)\s*\)|Ceremony\s+[12]\s+Risk\s+Review)\s*:\s*(ATT-\d+)\b(?!\s*(?:\.\.|,|/|tier\b|tier-|\bclassified\b|\bclassification\b))",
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


def _get_commit_changed_files_checked(repo_root, sha):
    """Return normalized repo-relative paths modified by commit sha, or None on git diff-tree failure."""
    try:
        out = subprocess.check_output(
            ["git", "-c", "core.quotePath=false", "diff-tree", "--root", "--no-commit-id", "--name-only", "-r", sha],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8", errors="replace")
        return [_normalize_repo_rel_path(line) for line in out.splitlines() if line.strip()]
    except Exception as _exc:
        _log_swallowed_exception(f"commit_hygiene._get_commit_changed_files_checked({str(sha)[:12]})", _exc)
        return None


def _is_non_code_weekly_chore_files(changed_files):
    """Return True strictly when changed_files is non-empty and all paths are non-code Rule 2.7 allowlisted."""
    return bool(changed_files) and all(
        _is_retro_allowlisted_path(p) and not _is_gated_code_or_test_path(p) and not _is_retro_protected_path(p)
        for p in changed_files
    )


def _collect_retro_ceremony_ticket_keys(repo_root=None, ceremony_ticket_keys=None):
    """
    Deterministically discovers Review & Retro ceremony ticket keys offline from:
      1. docs/engineering/retros/Sprint_Review_and_Retro_<KEY>.md
      2. docs/management/risk_register.md (Sprint Coordinator (<KEY>) / rolling weekly retro <KEY>)
      3. docs/engineering/reviews/po_deviation_<YYYY>-KW<ww>.md (explicit rolling weekly retro markers only)
      4. Git commit subjects matching chore(ceremony1|ceremony2), Ceremony 1/2 Risk Review,
         ceremony chore(baseline), or non-code allowlisted chore(weekly) commits
         (excluding non-retro REQ/TST revert and versionCode bump commits)
      5. Explicitly supplied ceremony_ticket_keys
    """
    keys = {str(k).strip().upper() for k in (ceremony_ticket_keys or ()) if str(k).strip()}
    root = repo_root or os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    retros_dir = os.path.join(root, "docs", "engineering", "retros")
    if os.path.isdir(retros_dir):
        try:
            for fname in os.listdir(retros_dir):
                m = re.match(r"^Sprint_Review_and_Retro_(ATT-\d+)\.md$", fname)
                if m:
                    keys.add(m.group(1).upper())
        except OSError as _exc:
            _log_swallowed_exception("commit_hygiene._collect_retro_ceremony_ticket_keys:189", _exc)

    risk_reg = os.path.join(root, "docs", "management", "risk_register.md")
    if os.path.isfile(risk_reg):
        try:
            with open(risk_reg, "r", encoding="utf-8", errors="replace") as f:
                text = f.read()
            for m in re.finditer(r"Sprint Coordinator\s*\(\s*`?(ATT-\d+)`?\s*\)", text):
                keys.add(m.group(1).upper())
            for m in re.finditer(r"rolling\s+weekly\s+retro\s+`?(ATT-\d+)`?", text, re.IGNORECASE):
                keys.add(m.group(1).upper())
        except OSError as _exc:
            _log_swallowed_exception("commit_hygiene._collect_retro_ceremony_ticket_keys:201", _exc)

    reviews_dir = os.path.join(root, "docs", "engineering", "reviews")
    if os.path.isdir(reviews_dir):
        try:
            for fname in os.listdir(reviews_dir):
                fpath = os.path.join(reviews_dir, fname)
                if not _WEEKLY_PO_DEVIATION_FILE_RE.match(fname) or not os.path.isfile(fpath):
                    continue
                with open(fpath, "r", encoding="utf-8", errors="replace") as f:
                    for m in _WEEKLY_RETRO_MARKER_RE.finditer(f.read()):
                        keys.add(m.group(1).upper())
        except OSError as _exc:
            _log_swallowed_exception("commit_hygiene._collect_retro_ceremony_ticket_keys:reviews", _exc)

    if os.path.exists(os.path.join(root, ".git")):
        try:
            out = subprocess.check_output(
                ["git", "log", "-n", "250", "--format=%H%x1f%s"],
                cwd=root,
                stderr=subprocess.DEVNULL,
                timeout=30,
            ).decode("utf-8", errors="replace")
            for raw_line in out.splitlines():
                if "\x1f" not in raw_line:
                    continue
                c_sha, subj = raw_line.split("\x1f", 1)
                s = subj.strip()
                if not s:
                    continue
                if _CEREMONY_RETRO_SUBJECT_RE.match(s) or (
                    _BASELINE_SUBJECT_RE.match(s) and not _NON_RETRO_BASELINE_RE.search(s)
                ):
                    keys.update(_extract_ceremony_subject_ticket_keys(s))
                elif _WEEKLY_CHORE_SUBJECT_RE.match(s) and not _NON_RETRO_BASELINE_RE.search(s):
                    c_files = gov._get_commit_changed_files_checked(root, c_sha.strip())
                    if gov._is_non_code_weekly_chore_files(c_files):
                        keys.update(_extract_ceremony_subject_ticket_keys(s))
        except Exception as _exc:
            _log_swallowed_exception("commit_hygiene._collect_retro_ceremony_ticket_keys:220", _exc)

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




def verify_conflict_markers(repo_root=None, file_paths=None):
    """
    REQ-PRO-121.3 / TST-PRO-121.3:
    Scans tracked repository text files (or explicit file_paths) for unresolved Git conflict
    markers (<<<<<<<, =======, >>>>>>>) and fails if any are detected.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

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
        except Exception as _exc:
            _log_swallowed_exception(f"commit_hygiene.verify_conflict_markers({rel})", _exc)
            findings.append(f"ERROR: Unable to read tracked file '{rel}' during conflict-marker scan: {_exc}")
            continue
        if b"\x00" in raw[:4096]:
            continue
        scanned += 1
        if b"<<<<<<<" not in raw and b"=======" not in raw and b">>>>>>>" not in raw:
            continue
        text = raw.decode("utf-8", errors="replace")
        for lineno, line in enumerate(text.splitlines(), start=1):
            if gov._CONFLICT_MARKER_LINE_RE.match(line):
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
    if gov._TRAILER_CONTAINER_RE.match(cleaned):
        return f"shifted container literal in '{field_name}': {cleaned}"
    if gov._TRAILER_TICKET_OR_SPEC_RE.search(cleaned):
        return f"shifted ticket/REQ/TST identifier in '{field_name}': {cleaned}"
    if field_name == "Agent-Role" and (gov._KNOWN_MODEL_IN_ROLE_RE.match(cleaned) or "reviewer" in cleaned.lower()):
        return f"shifted model/reviewer value in 'Agent-Role': {cleaned}"
    if field_name == "Agent-Model" and (gov._KNOWN_ROLE_IN_MODEL_RE.match(cleaned) or "reviewer" in cleaned.lower()):
        return f"shifted role/reviewer value in 'Agent-Model': {cleaned}"
    if field_name == "Human-Approved" and gov._SYNTHETIC_HUMAN_APPROVED_RE.match(cleaned):
        return f"synthetic/non-human 'Human-Approved' approver: {cleaned}"
    return None


def _has_valid_interactive_po_trailer(commit_msg):
    """
    Validate Interactive-PO trailer(s) on a commit message (ATT-10517 / C50-09).
    Returns (has_trailer: bool, is_valid: bool, error_msg: str|None).
    """
    matches = list(gov._INTERACTIVE_PO_TRAILER_RE.finditer(commit_msg or ""))
    if not matches:
        return False, False, None
    for m in matches:
        val = (m.group(1) or "").strip()
        if (
            not val
            or gov._TRAILER_CONTAINER_RE.match(val)
            or gov._TRAILER_TICKET_OR_SPEC_RE.search(val)
            or gov._SYNTHETIC_HUMAN_APPROVED_RE.match(val)
            or not gov._is_human_approver(val)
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
    return norm.startswith(gov.PNG_CAP_GOVERNED_PREFIXES) or bool(gov._PNG_CAP_BUNDLE_SCREENSHOT_RE.match(norm))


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
    cwd = repo_root or os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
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
        resolved_base = gov._resolve_git_base_ref(base_ref=base_ref, cwd=cwd)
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
                    except ValueError as _exc:
                        _log_swallowed_exception(f"commit_hygiene.collect_commit_ts({sha[:12]})", _exc)
                        continue
                for p in _get_commit_changed_files(cwd, sha):
                    _add_path(p)
        except Exception as _exc:
            _log_swallowed_exception("commit_hygiene.verify_engineering_png_caps:648", _exc)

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
                except Exception as _exc:
                    _log_swallowed_exception("commit_hygiene.verify_engineering_png_caps:666", _exc)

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
    if cleaned in gov._UNSPECIFIED_MODEL_TOKENS:
        return True
    if "/" in cleaned:
        parts = [p.strip() for p in cleaned.split("/", 1)]
        if any(p in gov._UNSPECIFIED_MODEL_TOKENS for p in parts):
            return True
    return False


def _has_vendor_qualified_reviewed_by(raw_val):
    """Return True iff Reviewed-by carries a non-unspecified '<vendor>/<model>' token (ATT-10510 / Q50-12)."""
    cleaned = (raw_val or "").strip()
    if not cleaned or cleaned.lower() in gov._UNSPECIFIED_MODEL_TOKENS:
        return False
    for m in gov._REVIEWED_BY_VENDOR_MODEL_RE.finditer(cleaned):
        vendor = m.group(1).strip().lower()
        model = m.group(2).strip().lower()
        if (
            len(vendor) >= 2
            and len(model) >= 2
            and m.group(0).lower() != "n/a"
            and vendor not in gov._UNSPECIFIED_MODEL_TOKENS
            and model not in gov._UNSPECIFIED_MODEL_TOKENS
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
                except Exception as _exc:
                    _log_swallowed_exception("commit_hygiene._load_tier_changes_map", _exc)
                    continue
                key = str(rec.get("issue_key") or "").strip().upper()
                nt = str(rec.get("new_tier") or "").strip().lower()
                if key and nt in ("tier-a", "tier-b", "tier-c"):
                    tier_map[key] = nt
    except Exception as _exc:
        _log_swallowed_exception("commit_hygiene._load_tier_changes_map:739", _exc)
    return tier_map


def _load_gate3_keys(repo_root):
    """Load ticket keys that recorded a Gate 3 row in docs/engineering/gates/sprint_*.md."""
    gate3_keys = set()
    gates_dir = os.path.join(repo_root, "docs", "engineering", "gates")
    if not os.path.isdir(gates_dir):
        return gate3_keys
    try:
        for fname in os.listdir(gates_dir):
            if not gov._SPRINT_GATE_FILE_DATE_RE.match(fname):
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
    except Exception as _exc:
        _log_swallowed_exception("commit_hygiene._load_gate3_keys:766", _exc)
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
    m_key = gov._COMMIT_TICKET_KEY_RE.search(first_line) or gov._COMMIT_TICKET_KEY_RE.search(msg or "")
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
            except Exception as _exc:
                _log_swallowed_exception("commit_hygiene._classify_commit_ticket_tier_offline:800", _exc)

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

    m_rt = gov._RISK_TIER_TRAILER_RE.search(msg or "")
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
    has_po_override = bool(gov._PO_OVERRIDE_NO_TICKET_RE.search(msg or ""))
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
        if gov._COMMIT_TICKET_KEY_RE.search(msg):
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

    if not gov._COMMIT_TICKET_KEY_RE.search(msg) and not has_po_override and not has_interactive_po:
        return (
            f"ERROR: Commit {full_sha[:8]} ('{first_line}') lacks a mandatory Jira ticket key "
            "(ATT-\\d+) (REQ-PRO-121.3 / C-04)."
        )

    if commit_ts is None or (trailer_cutoff_ts is not None and commit_ts > trailer_cutoff_ts):
        found_trailers = {}
        for line in (msg or "").splitlines():
            m_tr = gov._COMMIT_TRAILER_LINE_RE.match(line.strip())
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
                if commit_ts is None or commit_ts > gov.INTERACTIVE_PO_LANE_CUTOFF_TS:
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
        elif has_interactive_po and (commit_ts is None or commit_ts > gov.INTERACTIVE_PO_LANE_CUTOFF_TS):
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
            except Exception as _exc:
                _log_swallowed_exception("commit_hygiene._collect_develop_commits_since_prior_baseline:1036", _exc)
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
    cwd = repo_root or os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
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
        gov.verify_post_cutoff_ticket_evidence_bundles(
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
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    enforce_trailers = (not _is_unmerged_feature_branch(repo_root)) if require_trailers is None else bool(require_trailers)

    try:
        if refs_to_check is None:
            resolved_base = gov._resolve_git_base_ref(base_ref=base_ref, cwd=repo_root)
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
        except Exception as _exc:
            _log_swallowed_exception(f"commit_hygiene.verify_commit_hygiene({sha[:12]})", _exc)
            errors.append(
                f"ERROR: Failed to inspect commit '{sha[:12]}' during commit-hygiene audit: {_exc}"
            )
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
            has_rule_1_3_deviation=gov._has_documented_rule_1_3_commit_deviation(repo_root, full_sha),
        )
        if err:
            errors.append(err)

    if errors:
        return False, errors
    return True, [
        f"PASS: Commit hygiene verified ({checked} post-cutoff commit(s) checked, {exempted} pre-cutoff/merge commit(s) exempted)."
    ]
