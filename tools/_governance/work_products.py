"""Modularized governance subsystem `work_products` behind `tools/verify_requirement_governance.py`."""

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
_MILESTONE_LABEL_RE = re.compile(r"^V\d+\.\d+\.\d+(?:-[A-Za-z0-9._-]+)?$")
_ISO_DATE_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
_BASELINE_VALUE_RE = re.compile(
    r"^\s*(\d{4}-KW\d{2}|V\d+\.\d+\.\d+(?:-[A-Za-z0-9._-]+)?)\s*@\s*([0-9a-fA-F]{7,40})\s*$"
)
_WORKING_TIP_CLEAN_RE = re.compile(r"^\s*Clean(?:\s*@\s*([0-9a-fA-F]{7,40}))?\s*$")
_WORKING_TIP_DELTA_RE = re.compile(
    r"^\s*(Reviewed|Draft)\s*\(\s*delta\s+since\s+([0-9a-fA-F]{7,40})\s*\)\s*$"
)


def is_valid_milestone_label(val):
    """Returns True for canonical release milestone labels (e.g. 'V5.0.0-rc1', 'V5.0.0') (REQ-PRO-190.3)."""
    return bool(val and _MILESTONE_LABEL_RE.match(str(val).strip()))


def parse_last_approved_baseline(val):
    """Parses '**Last-Approved-Baseline**: <YYYY-KWww|V-milestone> @ <SHA>' into (anchor_label, sha_lower) or None."""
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
    milestone = str(rec.get("milestone") or "").strip()
    if milestone and not is_valid_milestone_label(milestone):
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
    return (
        str(rec.get("iso_week") or "").strip(),
        str(rec.get("baseline_sha") or "").strip().lower(),
        str(rec.get("approver") or "").strip(),
        str(rec.get("human_approved_trailer") or "").strip(),
        round(float(rec.get("minutes")), 1),
        str(rec.get("notes") or ""),
        rec.get("recorded_at"),
        str(rec.get("milestone") or "").strip(),
    )


def _snapshot_matches_approved_row(snap_text, rec, resolved_sha):
    target_sig = _po_session_row_signature(rec)
    for sln in (snap_text or "").splitlines():
        s = sln.strip()
        if not s:
            continue
        try:
            srec = json.loads(s)
        except Exception as _exc:
            _log_swallowed_exception("work_products._po_session_snapshot_match", _exc)
            continue
        if _is_syntactic_po_session_record(srec) and _po_session_row_signature(srec) == target_sig and _sha_prefix_match(str(srec.get("baseline_sha") or ""), resolved_sha):
            return True
    return False


def _validate_po_session_record(rec, repo_root=None, require_trailer_commit=True, require_signed=None, allow_legacy_cumulative=True):
    """Git-backed authenticity validation for APPROVED po_sessions.jsonl row (REQ-PRO-165.1/.4). Returns (ok, reason, meta)."""
    if not _is_syntactic_po_session_record(rec):
        return False, "failed syntactic APPROVED record / mandatory Human-Approved baseline=<sha> checks", {}
    root = repo_root or os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
    eff_signed = _resolve_require_signed(require_signed)
    iso_week = str(rec.get("iso_week") or "").strip()
    baseline_sha = str(rec.get("baseline_sha") or "").strip()
    approver = str(rec.get("approver") or "").strip()
    trailer = str(rec.get("human_approved_trailer") or "").strip()
    trailer_sha = _PO_SESSION_TRAILER_BASELINE_RE.match(trailer).group(2).strip()

    rc_rev, out_rev = gov._git_run_checked(["rev-parse", "--verify", "--quiet", f"{baseline_sha}^{{commit}}"], root)
    resolved_sha = out_rev.strip().lower()
    if rc_rev != 0 or not re.match(r"^[0-9a-f]{40}$", resolved_sha) or not _sha_prefix_match(baseline_sha, resolved_sha):
        return False, f"baseline_sha '{baseline_sha}' does not resolve to a real git commit in {root}", {}
    if not _sha_prefix_match(trailer_sha, resolved_sha):
        return False, f"trailer baseline '{trailer_sha}' does not match resolved baseline commit '{resolved_sha}'", {}

    meta = {"iso_week": iso_week, "resolved_baseline_sha": resolved_sha, "session_sha": None, "legacy_grandfathered": False, "sig_status": None, "advisory": None}
    if not require_trailer_commit:
        return True, "ok (staged baseline commit verified)", meta

    rc_log, out_log = gov._git_run_checked(["log", "HEAD", "--fixed-strings", f"--grep={trailer}", "--format=%H"], root)
    candidates = [ln.strip().lower() for ln in out_log.splitlines() if ln.strip()] if rc_log == 0 else []
    matched_sha, rejections = None, []
    for c_sha in candidates:
        rc_b, body = gov._git_run_checked(["show", "-s", "--format=%B", c_sha], root)
        if rc_b != 0 or trailer not in [ln.strip() for ln in body.splitlines()]:
            continue
        if _commit_has_unapproved_agent_contamination(body):
            rejections.append(f"commit {c_sha[:8]} carries autonomous agent trailers without valid Interactive-PO:")
            continue
        if gov._git_run_checked(["merge-base", "--is-ancestor", resolved_sha, c_sha], root)[0] != 0:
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
            rc_lr, out_lr = gov._git_run_checked(["rev-parse", "--verify", "--quiet", f"{exp_sha}^{{commit}}"], root)
            rc_lb, leg_body = gov._git_run_checked(["show", "-s", "--format=%B", exp_sha], root)
            has_ha = any(exp_app in m.group(1) and not _SYNTHETIC_HUMAN_APPROVED_RE.match(m.group(1).strip()) for m in _HUMAN_APPROVED_LINE_RE.finditer(leg_body or ""))
            if (rc_lr == 0 and out_lr.strip().lower() == exp_sha and rc_lb == 0 and has_ha
                    and gov._git_run_checked(["merge-base", "--is-ancestor", resolved_sha, exp_sha], root)[0] == 0
                    and gov._git_run_checked(["merge-base", "--is-ancestor", exp_sha, "HEAD"], root)[0] == 0
                    and not _commit_has_unapproved_agent_contamination(leg_body)):
                matched_sha = exp_sha
                meta["legacy_grandfathered"] = True

    if matched_sha is None:
        return False, "; ".join(rejections) if rejections else f"no reachable git commit carries exact Human-Approved trailer '{trailer}' with ancestor {resolved_sha[:8]}", meta

    meta["session_sha"] = matched_sha
    rc_sig, out_sig = gov._git_run_checked(["show", "-s", "--format=%G?", matched_sha], root)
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


def _parse_strict_iso_date(val):
    s = str(val or "").strip()
    if not _ISO_DATE_RE.match(s):
        return None
    try:
        return datetime.date.fromisoformat(s)
    except ValueError:
        return None


def _validate_non_approval_po_row(rec, st, lineno):
    """Enforces zero synthetic approvals and valid schema on PLANNED_ABSENCE / PLANNED_ABSENCE_CLEARED / ASYNC_ACTIVE rows (REQ-PRO-190)."""
    for forbidden in ("approver", "human_approved_trailer", "baseline_sha", "deviation"):
        if rec.get(forbidden) not in (None, ""):
            return f"ERROR: po_sessions.jsonl line {lineno} ({st}) must not set '{forbidden}' (zero synthetic approvals; REQ-PRO-190)."
    if st == "PLANNED_ABSENCE":
        s_raw, e_raw = rec.get("start_date"), rec.get("end_date")
        if s_raw is not None or e_raw is not None:
            sd, ed = _parse_strict_iso_date(s_raw), _parse_strict_iso_date(e_raw)
            if sd is None or ed is None or sd > ed:
                return f"ERROR: po_sessions.jsonl line {lineno} (PLANNED_ABSENCE) has invalid date range '{s_raw}'..'{e_raw}' (expected YYYY-MM-DD with start_date <= end_date; REQ-PRO-190.2)."
        elif not re.match(r"^\d{4}-KW\d{2}$", str(rec.get("iso_week") or "").strip()):
            return f"ERROR: po_sessions.jsonl line {lineno} (PLANNED_ABSENCE) requires start_date/end_date or valid iso_week (REQ-PRO-190.2)."
    elif st == "PLANNED_ABSENCE_CLEARED":
        if _parse_strict_iso_date(rec.get("cleared_date")) is None:
            return f"ERROR: po_sessions.jsonl line {lineno} (PLANNED_ABSENCE_CLEARED) requires valid ISO cleared_date YYYY-MM-DD (REQ-PRO-190.2)."
    elif st == "ASYNC_ACTIVE":
        wk = str(rec.get("iso_week") or "").strip()
        cnt = rec.get("async_accepted_count")
        if not re.match(r"^\d{4}-KW\d{2}$", wk) or isinstance(cnt, bool) or not isinstance(cnt, int) or cnt < 1:
            return f"ERROR: po_sessions.jsonl line {lineno} (ASYNC_ACTIVE) requires valid iso_week and integer async_accepted_count >= 1 (REQ-PRO-190.1)."
    return None


def load_authentic_po_sessions(repo_root=None, po_sessions_path=None, require_trailer_commit=True, require_signed=None, allow_legacy_cumulative=True):
    """Loads authentic git-backed Human-Approved baseline records (latest per week + distinct milestone anchors) from po_sessions.jsonl."""
    root = repo_root or os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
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
                    except Exception as _exc:
                        _log_swallowed_exception("work_products.load_authentic_po_sessions:301", _exc)
    except OSError:
        return []
    latest_weekly_by_week = {}
    latest_by_milestone = {}
    latest_by_week = resolve_latest_po_sessions(raw_records)
    for rec in raw_records:
        wk = str(rec.get("iso_week") or "").strip()
        ms = str(rec.get("milestone") or "").strip()
        if ms:
            latest_by_milestone[ms] = rec
        elif wk:
            latest_weekly_by_week[wk] = rec
    candidates = []
    seen_ids = set()
    for wk in sorted(latest_by_week):
        rec = latest_weekly_by_week.get(wk) or latest_by_week[wk]
        if id(rec) not in seen_ids:
            seen_ids.add(id(rec))
            candidates.append(rec)
    for ms in sorted(latest_by_milestone):
        rec = latest_by_milestone[ms]
        if id(rec) not in seen_ids:
            seen_ids.add(id(rec))
            candidates.append(rec)
    return [
        rec for rec in candidates
        if gov._is_authentic_po_session_record(
            rec,
            repo_root=root,
            require_trailer_commit=require_trailer_commit,
            require_signed=require_signed,
            allow_legacy_cumulative=allow_legacy_cumulative,
        )
    ]


def verify_po_sessions_ledger(repo_root=None, po_sessions_path=None, require_signed=None, allow_legacy_cumulative=True):
    """Audits every row in po_sessions.jsonl (APPROVED authenticity, PLANNED_ABSENCE/ASYNC_ACTIVE zero-approval schema, malformed JSON, cross-week replay)."""
    root = repo_root or os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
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
        if st in ("PLANNED_ABSENCE", "PLANNED_ABSENCE_CLEARED", "ASYNC_ACTIVE"):
            row_err = _validate_non_approval_po_row(rec, st, lineno)
            if row_err:
                errors.append(row_err)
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


def is_authentic_baseline_anchor(anchor_label, sha, po_sessions):
    """Checks whether (iso_week|milestone, sha) matches an authentic Human-Approved po_sessions.jsonl record."""
    if not anchor_label or not sha:
        return False
    lbl = str(anchor_label).strip()
    for rec in po_sessions or ():
        rec_ms = str(rec.get("milestone") or "").strip()
        if (rec.get("iso_week") == lbl or (rec_ms and rec_ms == lbl)) and _sha_prefix_match(sha, rec.get("baseline_sha", "")):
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
            po_sessions = gov.load_authentic_po_sessions(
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
                except Exception as _exc:
                    _log_swallowed_exception("work_products._resolve_git_base_ref:544", _exc)
            if best_sb:
                effective_base = best_sb
        except Exception as _exc:
            _log_swallowed_exception("work_products._resolve_git_base_ref:548", _exc)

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
        except Exception as _exc:
            _log_swallowed_exception("work_products._resolve_git_base_ref:565", _exc)
    for cand in ref_candidates:
        try:
            subprocess.check_output(
                ["git", "rev-parse", "--verify", cand],
                cwd=cwd,
                stderr=subprocess.DEVNULL,
                timeout=30,
            )
            return cand
        except Exception as _exc:
            _log_swallowed_exception("work_products._resolve_git_base_ref:576", _exc)
    return None


def discover_governed_work_products(repo_root=None):
    """
    Returns sorted repo-relative paths of all governed work-product markdown files (REQ-PRO-120).
    In a Git repository, restricts discovery to tracked/staged files via `git ls-files` so
    untracked or gitignored local drafts (e.g. docs/management/schichtbetrieb.md) are ignored;
    falls back to filesystem listing only outside Git repositories.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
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
        except Exception as _exc:
            _log_swallowed_exception("work_products.discover_governed_work_products:647", _exc)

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
    except Exception as _exc:
        _log_swallowed_exception("work_products._resolve_first_parent_log_base:781", _exc)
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
    except Exception as _exc:
        _log_swallowed_exception("work_products._inspect_git_path_signoff:843", _exc)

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
            except Exception as _exc:
                _log_swallowed_exception("work_products._approved_session_keys:869", _exc)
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
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    sessions_rel = os.path.join("docs", "engineering", "reviews", "po_sessions.jsonl")
    resolved_sessions_path = po_sessions_path or os.path.join(repo_root, sessions_rel)
    authentic_sessions = gov.load_authentic_po_sessions(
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
                    f"(expected '<YYYY-KWww> @ <SHA>' or '<V-milestone> @ <SHA>') (REQ-PRO-120.2)."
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
                                    rc_cm, cm_body = gov._git_run_checked(["show", "-s", "--format=%B", s_sha], repo_root)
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

