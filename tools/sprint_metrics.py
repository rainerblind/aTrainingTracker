#!/usr/bin/env python3
"""
tools/sprint_metrics.py

Höchstmaß [Target PA 4.1/4.2 — CL3–CL5 Not Yet Claimed]: Automated Quantitative Sprint Metrics
& Statistical Process Control (bounded [0, 100] p-chart / clamped limits & process_version baselines).

Extracts Gate 1–5 First-Time-Pass-Rates (FTPR), empirical Swiss Cheese layer
defect escape rates (p1..p6), terminal Human Acceptance Rate, and velocity directly
from Jira [ROLE: agent2] subtask review comments. Persists time-series to
docs/engineering/metrics/process_metrics.jsonl and calculates bounded SPC control limits.
"""

import datetime
import json
import math
import os
import re
import sys
from pathlib import Path

try:
    from zoneinfo import ZoneInfo

    _SCHICHT_LOCAL_TZ = ZoneInfo("Europe/Berlin")
except ImportError:  # pragma: no cover - defensive fallback
    _SCHICHT_LOCAL_TZ = datetime.timezone(datetime.timedelta(hours=1))

_TOOLS_DIR = str(Path(__file__).resolve().parent)
if _TOOLS_DIR not in sys.path:
    sys.path.insert(0, _TOOLS_DIR)

try:
    from check_static_analysis_baselines import (
        collect_baseline_metrics,
        format_static_analysis_lines,
    )
except ImportError:  # pragma: no cover - defensive fallback
    collect_baseline_metrics = None
    format_static_analysis_lines = None

ADVISORY_COMMIT_PROD_MIN_PERCENT = 65.0
ADVISORY_GATE3_MAX_REVISION_RATE_PERCENT = 35.0

# Subtask stage markers mapping to Gate numbers
STAGE_MAP = {
    1: {"prefix": "[analysis]", "aliases": ("[analysis]",), "name": "Analysis (Gate 1)"},
    2: {"prefix": "[req & test spec]", "aliases": ("[req & test spec]",), "name": "Req & Test Spec (Gate 2)"},
    3: {
        "prefix": "[impl-plan]",
        "aliases": ("[impl-plan]", "[implementation plan]"),
        "name": "Impl-Plan (Gate 3)",
    },
    4: {"prefix": "[implementation]", "aliases": ("[implementation]",), "name": "Implementation (Gate 4)"},
    5: {"prefix": "[test]", "aliases": ("[test]",), "name": "Test (Gate 5)"},
    6: {"prefix": "[final review (agent)]", "aliases": ("[final review (agent)]",), "name": "Final Review (Agent) (Gate 6)"},
}

FINAL_REVIEW_BOUNCE_RE = re.compile(
    r"(?:\[FINAL REVIEW \(AGENT\)\s*[—\-]+\s*BOUNCE\s+(\d+)/(?:3|5)\]|Final Review \(Agent\)\s*BOUNCE\s*\(?(\d+)/(?:3|5)\)?)",
    re.IGNORECASE,
)
FINAL_REVIEW_PASS_RE = re.compile(
    r"(?:\[FINAL REVIEW \(AGENT\)\s*[—\-]+\s*PASS\]|Final Review \(Agent\)\s*PASS)",
    re.IGNORECASE,
)
FINAL_REVIEW_ESCALATED_RE = re.compile(
    r"(?:\[FINAL REVIEW \(AGENT\)\s*[—\-]+\s*ESCALATED|Final Review \(Agent\)\s*ESCALATED)",
    re.IGNORECASE,
)

DEFAULT_METRICS_PATH = "docs/engineering/metrics/process_metrics.jsonl"
SCHICHT_METRICS_CACHE_ENV_VAR = "ATT_SCHICHT_METRICS_CACHE"
DEFAULT_SCHICHT_METRICS_CACHE_FILENAME = "schicht_metrics_cache.jsonl"
ACTIVE_PROCESS_VERSION = "aaa-v2"
MIN_SPC_SUBTASK_SAMPLE = 8
MAN3_BP8_TIMEBOX_THRESHOLD_MINUTES = 30.0
_SCHICHT_NOMINAL_END_MAP = {
    "01": (15, 0, 0, "01_Früh"),
    "02": (22, 0, 0, "02_Spät"),
    "03": (5, 0, 1, "03_Nacht"),
}
_SCHICHT_NAME_RE = re.compile(
    r"^(?:sprint[/\s]+)?(\d{4})-(\d{2})-(\d{2})_0([123])_(?:früh|frueh|spät|spaet|nacht)$",
    re.IGNORECASE,
)
SEVERITY_LEVELS = ("Critical", "Major", "Minor", "Cosmetic")
NON_FIX_RESOLUTION_LABELS = {
    "resolution-rejected": "Rejected",
    "resolution-duplicate": "Duplicate",
    "resolution-cannot-reproduce": "Cannot Reproduce",
}
TERMINAL_CLOSED_STATUSES = (
    "erledigt",
    "closed",
    "done",
    "abgelehnt",
    "rejected",
    "geschlossen",
    "resolved",
)
_EXPLICIT_GATE_VERDICT_PASS_RE = re.compile(
    r"(?<![A-Za-z0-9_-])\bGATE_VERDICT\s*:?\s*(?:PASS|APPROVED|FREIGABE)\b", re.IGNORECASE
)

_PER_SCHICHT_RETRO_PRIMARY_RE = re.compile(
    r"^\s*(?:\[[^\]]+\]\s*)?(?:sprint\s+)?review\s*(?:&|and)\s*retro(?:spective)?(?:\s+[-–—]\s*.*|\s*[-–—]\s*(?:\d|schicht\b).*|\s*:\s*.*|\s*\(.*\)\s*|\s*)$",
    re.IGNORECASE,
)
_PER_SCHICHT_RETRO_FALLBACK_RE = re.compile(
    r"^\s*(?:\[[^\]]+\]\s*)?(?:sprint\s+)?retro(?:spective)?(?:\s+[-–—]\s*.*|\s*[-–—]\s*(?:\d|schicht\b).*|\s*:\s*.*|\s*\(.*\)\s*|\s*)$",
    re.IGNORECASE,
)

# Anchored ceremony-title matchers for rolling weekly retro tickets (ATT-10426):
# avoids mid-sentence false positives on operational summaries containing KWnn + retro-review/retroactive/retro.
_WEEKLY_RETRO_WOCHEN_PREFIX_RE = re.compile(
    r"^\s*(?:\[[^\]]+\]\s*)?wochen\s+review\b",
    re.IGNORECASE,
)
_WEEKLY_RETRO_WEEKLY_PREFIX_RE = re.compile(
    r"^\s*(?:\[[^\]]+\]\s*)?weekly\s+review\s*(?:&|and)\s*retro(?:spective)?\b(?!-)",
    re.IGNORECASE,
)
_WEEKLY_RETRO_CEREMONY_THEN_KW_RE = re.compile(
    r"^\s*(?:\[[^\]]+\]\s*)?(?:(?:sprint|weekly|wochen)\s+)?(?:review\s*(?:&|and)\s*)?retro(?:spective)?\b(?!-)"
    r"(?:\s*[-–—:]\s*|\s*\(\s*|\s+)(?:20\d{2}-)?KW\d+\b(?:\s*\))?(?:\s*[-–—:(].*|\s*)$",
    re.IGNORECASE,
)
_WEEKLY_RETRO_KW_THEN_CEREMONY_RE = re.compile(
    r"^\s*(?:\[[^\]]+\]\s*)?(?:20\d{2}-)?KW\d+\b(?:\s*[-–—:]\s*|\s+)"
    r"(?:(?:sprint|weekly|wochen)\s+)?(?:review\s*(?:&|and)\s*)?retro(?:spective)?\b(?!-)"
    r"(?:\s*[-–—:(].*|\s*)$",
    re.IGNORECASE,
)


def is_weekly_retro_ticket(issue_or_fields):
    """Return True if an issue/fields dict represents a rolling weekly 'Wochen Review & Retro' ticket."""
    fields = issue_or_fields.get("fields", issue_or_fields) if isinstance(issue_or_fields, dict) else {}
    summary = str((fields or {}).get("summary") or "").strip()
    labels = {str(lbl).strip().lower() for lbl in ((fields or {}).get("labels") or []) if lbl}
    if "weekly-retro" in labels:
        return True
    if _WEEKLY_RETRO_WOCHEN_PREFIX_RE.search(summary):
        return True
    if _WEEKLY_RETRO_WEEKLY_PREFIX_RE.search(summary):
        return True
    if _WEEKLY_RETRO_CEREMONY_THEN_KW_RE.match(summary):
        return True
    if _WEEKLY_RETRO_KW_THEN_CEREMONY_RE.match(summary):
        return True
    return False


def is_per_schicht_retro_ceremony_ticket(issue_or_fields, allow_fallback=True):
    """
    Return True strictly for dedicated per-Schicht 'Review & Retro' ceremony tickets
    (excluding subtasks, Epics, Bugs, rolling weekly retro tickets, and product tickets
    that merely mention 'Review & Retro' inside a feature/improvement title).
    """
    fields = issue_or_fields.get("fields", issue_or_fields) if isinstance(issue_or_fields, dict) else {}
    if not isinstance(fields, dict):
        return False
    itype = fields.get("issuetype") or {}
    if itype.get("subtask", False):
        return False
    itype_name = str(itype.get("name") or "").strip().lower()
    if itype_name in ("sub-task", "subtask", "epic", "bug"):
        return False
    if is_weekly_retro_ticket(fields):
        return False
    summary = str(fields.get("summary") or "").strip()
    if not summary:
        return False
    if _PER_SCHICHT_RETRO_PRIMARY_RE.match(summary):
        return True
    if allow_fallback and _PER_SCHICHT_RETRO_FALLBACK_RE.match(summary):
        return True
    return False


def is_ceremony_retro_ticket(issue_or_fields):
    """Return True for any dedicated Retro ceremony ticket (per-Schicht or rolling weekly)."""
    fields = issue_or_fields.get("fields", issue_or_fields) if isinstance(issue_or_fields, dict) else {}
    if not isinstance(fields, dict):
        return False
    itype = fields.get("issuetype") or {}
    if itype.get("subtask", False):
        return False
    itype_name = str(itype.get("name") or "").strip().lower()
    if itype_name in ("sub-task", "subtask", "epic"):
        return False
    return is_weekly_retro_ticket(fields) or is_per_schicht_retro_ceremony_ticket(fields, allow_fallback=True)
_EXPLICIT_GATE_VERDICT_REV_RE = re.compile(
    r"(?<![A-Za-z0-9_-])\bGATE_VERDICT\s*:?\s*(?:REVISION(?:\s+REQUIRED)?|REWORK|FAIL(?:ED|ING|S)?)\b", re.IGNORECASE
)
_LEAD_VERDICT_LINE_RE = re.compile(
    r"^(?:[#*\s])*(?:(?:Final\s+)?Verdict\b[^:\n]*:\s*|Gate\s+\d+(?:\s*\([^)]*\))?(?:\s+[A-Za-z0-9&/() -]{0,40}?)?(?::\s*|\s+[-—]?\s*))(PASS|APPROVED|FREIGABE|REVISION(?:\s+REQUIRED)?|REWORK|FAIL(?:ED|ING|S)?)\b",
    re.IGNORECASE,
)
_NEGATED_PASS_RE = re.compile(
    r"(?:\b(?:not|never|no|without|did\s+not|didn't|is\s+not|are\s+not|was\s+not|were\s+not|will\s+not|won't|would\s+not|cannot|can't|keine[nr]?|nicht)\s+(?:be\s+)?(?:pass(?:ed)?|approved|freigabe|freigegeben|genehmigt|bestanden)\b|\bnon[-_](?:pass(?:ed)?|approved|freigabe)\b)",
    re.IGNORECASE,
)
_SUBTASK_VERDICT_REV_RE = re.compile(
    r"(?<![A-Za-z0-9_-])\b(?:REVISION(?:\s+REQUIRED)?|REWORK|FAIL(?:ED|ING|S)?)\b", re.IGNORECASE
)
_SUBTASK_VERDICT_PASS_RE = re.compile(
    r"(?<![A-Za-z0-9_-])\b(?:PASS|APPROVED|FREIGABE)\b", re.IGNORECASE
)
_RISK_RATING_RE = re.compile(
    r"(?:\*\*Risk\s*Rating\*\*|Risk\s*Rating)\s*:?\s*[\*`\[\s]*(Highest|Critical|High|Major|Medium|Minor|Low|Cosmetic)\b",
    re.IGNORECASE,
)


def _parse_iso_datetime(ts_str):
    """Parses Jira ISO-8601 timestamps (e.g. 2026-11-10T14:22:00.000+0100 or Z) into UTC datetime."""
    if not ts_str or not isinstance(ts_str, str):
        return None
    s = ts_str.strip()
    if not s:
        return None
    if s.endswith("Z"):
        s = s[:-1] + "+00:00"
    m_tz = re.search(r"([+-]\d{2})(\d{2})$", s)
    if m_tz:
        s = s[:m_tz.start()] + f"{m_tz.group(1)}:{m_tz.group(2)}"
    try:
        dt = datetime.datetime.fromisoformat(s)
        if dt.tzinfo is None:
            dt = dt.replace(tzinfo=datetime.timezone.utc)
        return dt.astimezone(datetime.timezone.utc)
    except ValueError:
        return None


def evaluate_schicht_timebox(
    sprint_name,
    recorded_at=None,
    threshold_minutes=MAN3_BP8_TIMEBOX_THRESHOLD_MINUTES,
):
    """
    Evaluate ASPICE MAN.3.BP8 Schicht schedule timebox adherence (ATT-10127 / G49-02).

    Nominal Schicht end boundaries in local time (Europe/Berlin, CET/CEST):
      - 01_Früh  -> 15:00 same day
      - 02_Spät  -> 22:00 same day
      - 03_Nacht -> 05:00 next day
    Flags an overrun deviation whenever `recorded_at` exceeds the nominal end by
    strictly more than `threshold_minutes` (default 30.0 min). Returns None for
    non-Schicht sprint names.
    """
    if not sprint_name or not isinstance(sprint_name, str):
        return None
    m = _SCHICHT_NAME_RE.match(sprint_name.strip())
    if not m:
        return None

    if recorded_at is None:
        recorded_utc = datetime.datetime.now(datetime.timezone.utc)
    elif isinstance(recorded_at, datetime.datetime):
        recorded_utc = (
            recorded_at.replace(tzinfo=datetime.timezone.utc)
            if recorded_at.tzinfo is None
            else recorded_at.astimezone(datetime.timezone.utc)
        )
    else:
        recorded_utc = _parse_iso_datetime(str(recorded_at))
        if recorded_utc is None:
            return None

    year, month, day = int(m.group(1)), int(m.group(2)), int(m.group(3))
    slot_key = f"0{m.group(4)}"
    end_hour, end_minute, day_offset, slot_label = _SCHICHT_NOMINAL_END_MAP[slot_key]
    nominal_end_naive = datetime.datetime(year, month, day, end_hour, end_minute) + datetime.timedelta(days=day_offset)
    nominal_end_local = nominal_end_naive.replace(tzinfo=_SCHICHT_LOCAL_TZ)
    nominal_end_utc = nominal_end_local.astimezone(datetime.timezone.utc)
    recorded_local = recorded_utc.astimezone(_SCHICHT_LOCAL_TZ)

    # Subtract UTC timestamps so cross-DST shifts (03_Nacht across spring/fall transitions) measure exact elapsed minutes.
    overrun_minutes = round((recorded_utc - nominal_end_utc).total_seconds() / 60.0, 1)
    if overrun_minutes == 0:
        overrun_minutes = 0.0
    threshold = float(threshold_minutes)
    is_overrun = overrun_minutes > threshold

    return {
        "standard": "MAN.3.BP8",
        "sprint_name": sprint_name.strip(),
        "schicht_slot": slot_label,
        "nominal_end_local": nominal_end_local.isoformat(),
        "recorded_at_local": recorded_local.isoformat(),
        "overrun_minutes": overrun_minutes,
        "threshold_minutes": threshold,
        "is_overrun": is_overrun,
        "status": "DEVIATION" if is_overrun else "WITHIN_TIMEBOX",
    }


def _summarize_bug_ages(ages_by_sev):
    """Computes open bug age summary (avg, max, >7d) overall and per severity."""
    all_ages = []
    per_sev = {}
    for sev in SEVERITY_LEVELS:
        vals = ages_by_sev.get(sev, [])
        all_ages.extend(vals)
        per_sev[sev] = {
            "count_with_created": len(vals),
            "avg": round(sum(vals) / len(vals), 1) if vals else 0.0,
            "max": round(max(vals), 1) if vals else 0.0,
            "gt_7d": sum(1 for v in vals if v > 7.0),
        }
    return {
        "count_with_created": len(all_ages),
        "avg": round(sum(all_ages) / len(all_ages), 1) if all_ages else 0.0,
        "max": round(max(all_ages), 1) if all_ages else 0.0,
        "gt_7d": sum(1 for v in all_ages if v > 7.0),
        "by_severity": per_sev,
    }


def _extract_bug_trend_point(record):
    """Extracts a compact per-sprint bug trend point from a process_metrics record."""
    pt = record.get("problem_trends")
    if not isinstance(pt, dict):
        return None
    by_sev = pt.get("by_severity") or {}
    age_obj = pt.get("open_bug_age_days") or {}
    return {
        "sprint_id": record.get("sprint_id"),
        "sprint_name": str(record.get("sprint_name") or record.get("sprint_id") or "Unknown"),
        "total_bugs": int(pt.get("total_bugs", 0) or 0),
        "open_bugs": int(pt.get("open_bugs", 0) or 0),
        "closed_bugs": int(pt.get("closed_bugs", 0) or 0),
        "fixed_awaiting_human": int(pt.get("fixed_awaiting_human", 0) or 0),
        "critical": int(by_sev.get("Critical", 0) or 0),
        "major": int(by_sev.get("Major", 0) or 0),
        "minor": int(by_sev.get("Minor", 0) or 0),
        "cosmetic": int(by_sev.get("Cosmetic", 0) or 0),
        "resolution_rate_percent": float(pt.get("resolution_rate_percent", 100.0) or 0.0),
        "avg_open_age_days": float(age_obj.get("avg", 0.0) or 0.0) if isinstance(age_obj, dict) else 0.0,
    }


def _build_bug_trend_history(current_record, history=None, max_entries=6):
    """Builds chronological multi-sprint bug trend history ending with current_record."""
    points = []
    seen = set()
    cur_sid = current_record.get("sprint_id")
    cur_sname = str(current_record.get("sprint_name") or "")
    for rec in (history or []):
        pt = _extract_bug_trend_point(rec)
        if not pt:
            continue
        if (cur_sid and pt.get("sprint_id") == cur_sid) or (cur_sname and pt.get("sprint_name") == cur_sname):
            continue
        key = (pt.get("sprint_id"), pt.get("sprint_name"))
        if key in seen:
            continue
        seen.add(key)
        points.append(pt)
    if max_entries > 1 and len(points) > (max_entries - 1):
        points = points[-(max_entries - 1):]
    cur_pt = _extract_bug_trend_point(current_record)
    if cur_pt:
        points.append(cur_pt)
    return points


def _render_ascii_bar(val, max_val, width=10):
    if max_val <= 0 or val <= 0:
        return "." * width
    filled = max(1, min(width, int(round((val / max_val) * width))))
    return ("#" * filled) + ("." * (width - filled))


def identify_gate_number(summary):
    """Determines Gate number (1..5) from subtask summary prefix (including aliases & numbered bounce suffixes)."""
    s_lower = (summary or "").lower()
    for g in range(1, 6):
        data = STAGE_MAP[g]
        prefixes = data.get("aliases") or (data["prefix"],)
        for prefix in prefixes:
            stem = prefix[:-1]
            if prefix in s_lower or re.search(rf"{re.escape(stem)}\s*-\s*bounce\s*\d+\]", s_lower):
                return g
    return None


def extract_text_from_comment_body(body):
    """
    REQ-PRO-092.2:
    Recursively extracts plain text from Atlassian Document Format (ADF) dicts
    or returns string bodies unmodified.
    """
    if isinstance(body, str):
        return body
    if isinstance(body, dict):
        texts = []

        def _recurse(node):
            if isinstance(node, dict):
                if node.get("type") == "text" and "text" in node:
                    texts.append(node["text"])
                for v in node.values():
                    _recurse(v)
            elif isinstance(node, list):
                for item in node:
                    _recurse(item)

        _recurse(body)
        return " ".join(texts)
    return str(body) if body is not None else ""


def parse_final_review_agent_verdicts_from_comments(comments):
    """
    REQ-PRO-058.4 / TST-PRO-058.4:
    Parses Stage 6 ('Final Review (Agent)') verdicts from parent issue comments.
    Returns list of verdict strings: ['PASS'], ['BOUNCE', 'PASS'], ['BOUNCE', 'BOUNCE', 'BOUNCE', 'ESCALATED'], etc.
    """
    verdicts = []
    for c in (comments or []):
        body = extract_text_from_comment_body(c.get("body", ""))
        if FINAL_REVIEW_BOUNCE_RE.search(body):
            verdicts.append("BOUNCE")
        elif FINAL_REVIEW_ESCALATED_RE.search(body):
            verdicts.append("ESCALATED")
        elif FINAL_REVIEW_PASS_RE.search(body):
            verdicts.append("PASS")
    return verdicts


def classify_comment_actor_role(comment, body_text=None):
    """Classifies comment evaluator role ('agent2', 'coordinator', 'agent1', 'human', or 'unknown')."""
    body = extract_text_from_comment_body(comment.get("body", "")) if body_text is None else body_text
    author = comment.get("author") or {}
    actor_name = (author.get("displayName") or author.get("name") or author.get("accountId") or "").lower()
    if "[Automated comment by AI Agent 1" in body or "agent1" in actor_name or "agent 1" in actor_name:
        return "agent1"
    if "[Automated comment by AI Coordinator" in body or "coordinator" in actor_name:
        return "coordinator"
    if (
        "[Automated comment by AI Agent 2" in body
        or "agent2" in actor_name
        or "agent 2" in actor_name
        or "reviewer" in actor_name
        or "auditor" in actor_name
    ):
        return "agent2"
    if "human" in actor_name:
        return "human"
    m_role = re.search(r"\[ROLE:\s*(agent1|coordinator|agent2|human)\]", body, re.IGNORECASE)
    if m_role:
        return m_role.group(1).lower()
    return "unknown"


def _strip_md_wrappers(s):
    """Strips lightweight Markdown emphasis/code wrappers (*, edge _, `) while preserving internal underscores (GATE_VERDICT, non_PASS)."""
    return re.sub(r"[*`]+|(?<![A-Za-z0-9])_+|_+(?![A-Za-z0-9])", "", s or "").strip()


def parse_subtask_verdict_from_text(body_text):
    """
    REQ-PRO-128.1: Parses Gate 1-5 subtask verdict ('PASS' or 'REVISION') from extracted comment text.
    Strips role/automated headers and Markdown emphasis wrappers, neutralizes negations BEFORE
    matching lead verdict lines, prioritizes explicit GATE_VERDICT / lead declarations over
    incidental body rubric words, and rejects negated PASS phrases.
    """
    text = extract_text_from_comment_body(body_text) if not isinstance(body_text, str) else body_text
    if not text:
        return None

    cleaned_lines = []
    for raw_line in text.splitlines():
        ln = re.sub(r"^\s*\[Automated comment by [^\]]+\]\s*", "", raw_line)
        ln = re.sub(r"^\s*\[ROLE:\s*[^\]]+\]\s*", "", ln, flags=re.IGNORECASE).strip()
        if ln:
            cleaned_lines.append(ln)
    if not cleaned_lines:
        return None

    cleaned_text = "\n".join(cleaned_lines)
    cleaned_no_neg = _NEGATED_PASS_RE.sub(" __NEGATED_PASS__ ", _strip_md_wrappers(cleaned_text))

    if _EXPLICIT_GATE_VERDICT_PASS_RE.search(cleaned_no_neg):
        return "PASS"
    if _EXPLICIT_GATE_VERDICT_REV_RE.search(cleaned_no_neg):
        return "REVISION"

    lead0 = _strip_md_wrappers(cleaned_lines[0])
    lead_candidates = []
    if len(cleaned_lines) >= 2 and lead0.endswith((":", "—", "-")):
        lead_candidates.append(f"{lead0} {_strip_md_wrappers(cleaned_lines[1])}")
    lead_candidates.append(lead0)

    for cand in lead_candidates:
        cand_no_neg = _NEGATED_PASS_RE.sub(" __NEGATED_PASS__ ", cand)
        # Explicit standalone leading verdict word (e.g. "Approved: fixed where tests did not pass")
        m_start = re.match(
            r"^(?:[#*\s])*(PASS|APPROVED|FREIGABE|REVISION(?:\s+REQUIRED)?|REWORK|FAIL(?:ED|ING|S)?)\b",
            cand_no_neg,
            re.IGNORECASE,
        )
        if m_start:
            tok = m_start.group(1).upper()
            return "PASS" if tok in ("PASS", "APPROVED", "FREIGABE") else "REVISION"

        m_lead = _LEAD_VERDICT_LINE_RE.match(cand_no_neg)
        if m_lead:
            prefix_before_verdict = cand_no_neg[:m_lead.start(1)]
            if "__NEGATED_PASS__" not in prefix_before_verdict and not _SUBTASK_VERDICT_REV_RE.search(prefix_before_verdict):
                tok = m_lead.group(1).upper()
                return "PASS" if tok in ("PASS", "APPROVED", "FREIGABE") else "REVISION"

        if "__NEGATED_PASS__" in cand_no_neg or _SUBTASK_VERDICT_REV_RE.search(cand_no_neg):
            return "REVISION"

    if _SUBTASK_VERDICT_REV_RE.search(cleaned_no_neg):
        return "REVISION"
    if "__NEGATED_PASS__" in cleaned_no_neg:
        return "REVISION"
    if _SUBTASK_VERDICT_PASS_RE.search(cleaned_no_neg):
        return "PASS"
    return None


def _map_risk_token(token):
    t = (token or "").strip().lower()
    return {
        "critical": "Highest",
        "highest": "Highest",
        "high": "High",
        "major": "High",
        "medium": "Medium",
        "minor": "Medium",
        "low": "Low",
        "cosmetic": "Low",
    }.get(t)


def _classify_issue_risk(issue, fields, repo_root=None):
    """
    REQ-PRO-128.3: Classifies risk bucket ('Low', 'Medium', 'High', 'Highest') from
    severity-* labels, [Highest]/[High]/[Low] summary tags, and Stage 1 Risk Rating before priority fallback.
    """
    for l in (fields.get("labels", []) or []):
        ll = str(l).strip().lower()
        if ll.startswith("severity-"):
            mapped = _map_risk_token(ll[len("severity-"):])
            if mapped:
                return mapped

    summary = fields.get("summary", "") or ""
    m_sum = re.search(r"\[(Highest|Critical|High|Major|Medium|Minor|Low|Cosmetic)\]", summary, re.IGNORECASE)
    if m_sum:
        mapped = _map_risk_token(m_sum.group(1))
        if mapped:
            return mapped

    raw_desc = fields.get("description", "")
    desc = extract_text_from_comment_body(raw_desc) if raw_desc else ""
    if desc:
        m_desc = _RISK_RATING_RE.search(desc)
        if m_desc:
            mapped = _map_risk_token(m_desc.group(1))
            if mapped:
                return mapped

    issue_key = issue.get("key", "")
    if repo_root and issue_key:
        analysis_path = Path(repo_root) / "docs" / "engineering" / "analysis" / f"{issue_key}_analysis.md"
        if analysis_path.is_file():
            try:
                m_ana = _RISK_RATING_RE.search(analysis_path.read_text(encoding="utf-8", errors="ignore"))
                if m_ana:
                    mapped = _map_risk_token(m_ana.group(1))
                    if mapped:
                        return mapped
            except OSError:
                pass

    priority_name = (fields.get("priority") or {}).get("name", "Medium")
    mapped = _map_risk_token(priority_name)
    return mapped if mapped else "Medium"


def parse_verdicts_from_comments(comments):
    """
    Parses Gate review verdicts from subtask comments.
    Identifies reviewer comments (agent2 / human) and determines PASS or REVISION.
    Returns list of verdict strings: ['PASS'], ['REVISION', 'PASS'], etc.
    """
    verdicts = []
    for c in (comments or []):
        body = extract_text_from_comment_body(c.get("body", ""))
        role = classify_comment_actor_role(c, body_text=body)
        if role not in ("agent2", "human"):
            continue
        verdict = parse_subtask_verdict_from_text(body)
        if verdict:
            verdicts.append(verdict)

    return verdicts


HUMAN_PO_ACCOUNT_ID = "712020:9d9c7abd-b9d3-4b45-b2e0-91c432c3ab78"
PO_REVIEW_COMMENT_MARKER = "[po review comment]"
PO_REVIEW_COMMENT_RE = re.compile(
    r"\bPO\s+Review\s*\(\s*(\d{4}-\d{2}-\d{2})[^)]*\)\s*:",
    re.IGNORECASE,
)
_PO_REJECTION_COMMENT_RE = re.compile(
    r"(?:\bn\.i\.o\.?\b|\babgelehnt\b|\brejected\b|\brevision needed\b|\bpo rejection\b)",
    re.IGNORECASE,
)
_PO_REJECTION_NEGATED_RE = re.compile(
    r"\b(?:not|never|no|nicht|kein(?:e[nr]?)?)\s+(?:rejected|abgelehnt)\b",
    re.IGNORECASE,
)


def _extract_po_comment_date(body_txt, comment_obj):
    """Extract YYYY-MM-DD date from 'PO Review (YYYY-MM-DD...):' or comment.created timestamp."""
    if body_txt:
        m = PO_REVIEW_COMMENT_RE.search(body_txt)
        if m:
            try:
                return datetime.date.fromisoformat(m.group(1))
            except ValueError:
                pass
    created_dt = _parse_iso_datetime((comment_obj or {}).get("created"))
    return created_dt.date() if created_dt is not None else None


def _comment_in_date_window(c_date, start_date=None, end_date=None):
    """Return True if c_date is inside [start_date, end_date] or c_date is unavailable."""
    if c_date is None:
        return True
    if start_date is not None and c_date < start_date:
        return False
    if end_date is not None and c_date > end_date:
        return False
    return True


def has_po_review_comment(issue, start_date=None, end_date=None):
    """
    Returns True if the issue carries a persisted PO review comment — either the canonical
    'PO Review (<YYYY-MM-DD>[, FixVersion ...]): ...' format (Rule 3.1 / set-fixversion)
    or legacy '[PO Review Comment]' marker, extracted from plain text or Jira v3 ADF —
    or a direct comment authored by the human PO (optionally bounded to [start_date, end_date]).
    """
    fields = issue.get("fields") or {}
    comments = issue.get("comments") or (fields.get("comment") or {}).get("comments") or []
    has_bounds = start_date is not None or end_date is not None
    for c in comments:
        body_txt = extract_text_from_comment_body(c.get("body", ""))
        author = c.get("author") or {}
        is_po_comment = (
            PO_REVIEW_COMMENT_MARKER in body_txt.lower()
            or bool(PO_REVIEW_COMMENT_RE.search(body_txt))
            or (author.get("accountId") == HUMAN_PO_ACCOUNT_ID and bool(body_txt.strip()))
        )
        if not is_po_comment:
            continue
        if has_bounds:
            c_date = _extract_po_comment_date(body_txt, c)
            if not _comment_in_date_window(c_date, start_date=start_date, end_date=end_date):
                continue
        return True
    return False


def is_po_rejection_issue(issue, start_date=None, end_date=None):
    """
    Return True if a non-ceremony parent issue represents an outright PO rejection (n.i.O. /
    Abgelehnt / Rejected / Revision needed bounce from PO review).
    """
    fields = (issue or {}).get("fields") or {}
    itype = fields.get("issuetype") or {}
    if itype.get("subtask") is True:
        return False
    itype_name = str(itype.get("name") or "").strip().lower()
    if itype_name in ("sub-task", "subtask", "unteraufgabe", "epic"):
        return False
    if is_ceremony_retro_ticket(issue):
        return False

    status_name = str((fields.get("status") or {}).get("name") or "").strip().lower()
    labels_norm = {str(lbl).strip().lower() for lbl in (fields.get("labels") or []) if lbl}
    if status_name in ("abgelehnt", "rejected"):
        is_non_po_bug_triage = bool(labels_norm & {"resolution-duplicate", "resolution-cannot-reproduce"})
        if not is_non_po_bug_triage or has_po_review_comment(issue, start_date=start_date, end_date=end_date):
            return True

    if status_name in TERMINAL_CLOSED_STATUSES or status_name in ("final review (human)", "final review"):
        return False

    has_bounds = start_date is not None or end_date is not None
    comments = issue.get("comments") or (fields.get("comment") or {}).get("comments") or []
    for c in comments:
        body_txt = extract_text_from_comment_body(c.get("body", ""))
        body_lower = body_txt.lower()
        author = c.get("author") or {}
        is_po_or_rev_ctx = (
            PO_REVIEW_COMMENT_MARKER in body_lower
            or bool(PO_REVIEW_COMMENT_RE.search(body_txt))
            or author.get("accountId") == HUMAN_PO_ACCOUNT_ID
            or "revision needed:" in body_lower
            or "po rejection" in body_lower
        )
        if not is_po_or_rev_ctx:
            continue
        if has_bounds:
            c_date = _extract_po_comment_date(body_txt, c)
            if not _comment_in_date_window(c_date, start_date=start_date, end_date=end_date):
                continue
        if _PO_REJECTION_COMMENT_RE.search(body_txt) and not _PO_REJECTION_NEGATED_RE.search(body_txt):
            return True
    return False


def _normalize_issue_type_bucket(issuetype_name, issuetype_id=""):
    """Normalize Jira issuetype into ('bug', 'verbesserung', 'feature', 'other')."""
    tid = str(issuetype_id or "").strip()
    tname = str(issuetype_name or "").strip().lower()
    if tid == "10006" or tname in ("bug", "fehler"):
        return "bug"
    if tid == "10008" or tname in ("verbesserung", "improvement"):
        return "verbesserung"
    if tid == "10007" or tname in ("feature", "new feature", "story"):
        return "feature"
    return "other"


def is_beifang_issue(issue):
    """
    Return True when issue is a Beifang sighting ticket ('review-beifang' label OR an
    outward 'Beifang' link 10039 pointing to the reviewed ticket — distinct from the
    reviewed parent ticket which holds inwardIssue).
    """
    fields = (issue or {}).get("fields") or {}
    labels_norm = {str(lbl).strip().lower() for lbl in (fields.get("labels") or []) if lbl}
    if "review-beifang" in labels_norm:
        return True
    for lk in (fields.get("issuelinks") or []):
        if str((lk.get("type") or {}).get("name") or "").strip().lower() == "beifang":
            if lk.get("outwardIssue"):
                return True
    return False


def _extract_beifang_stubs_from_parent_issues(parent_issues):
    """
    Extract Beifang target issue stubs from 'Beifang' (10039) or 'review-beifang'-only
    issuelinks on parent issues for per-sprint reporting.
    """
    stubs = []
    seen = set()
    for issue in (parent_issues or []):
        fields = (issue or {}).get("fields") or {}
        for lk in (fields.get("issuelinks") or []):
            link_type_name = str((lk.get("type") or {}).get("name") or "").strip().lower()
            if link_type_name == "beifang":
                target = lk.get("inwardIssue") or {}
                tkey = str(target.get("key") or "").strip().upper()
                if tkey and tkey not in seen:
                    seen.add(tkey)
                    stubs.append(target)
            else:
                target = lk.get("inwardIssue") or lk.get("outwardIssue") or {}
                tkey = str(target.get("key") or "").strip().upper()
                tfields = target.get("fields") or {}
                tlabels = {str(lbl).strip().lower() for lbl in (tfields.get("labels") or []) if lbl}
                if tkey and tkey not in seen and "review-beifang" in tlabels and "po-review-followup" not in tlabels:
                    seen.add(tkey)
                    stubs.append(target)
    return stubs


def classify_beifang_yield(beifang_issues, start_date=None, end_date=None, require_beifang_marker=True):
    """
    Classify Beifang ('review-beifang' / link 10039) tickets into Bug vs. Verbesserung/Feature
    with deduplicated issue keys and counts, optionally filtered to [start_date, end_date].
    Beifang tickets remain strictly excluded from single-ticket escape buckets and REQ/TST auto-revert.
    """
    all_keys = []
    bug_keys = []
    verbesserung_keys = []
    feature_keys = []
    refinement_keys = []
    other_keys = []
    seen_keys = set()
    has_bounds = start_date is not None or end_date is not None

    for iss in (beifang_issues or []):
        if not isinstance(iss, dict):
            continue
        raw_key = str(iss.get("key") or "").strip()
        if not raw_key:
            continue
        norm_key = raw_key.upper()
        if norm_key in seen_keys:
            continue

        fields = iss.get("fields") or {}
        itype = fields.get("issuetype") or {}
        if itype.get("subtask") is True:
            continue
        itype_name = str(itype.get("name") or "").strip()
        if itype_name.lower() in ("sub-task", "subtask", "unteraufgabe", "epic"):
            continue
        if is_ceremony_retro_ticket(iss):
            continue
        if require_beifang_marker and not iss.get("_from_beifang_inward_link") and not is_beifang_issue(iss):
            continue

        if has_bounds and fields.get("created"):
            created_dt = _parse_iso_datetime(str(fields.get("created")))
            if created_dt is None:
                try:
                    c_date = datetime.date.fromisoformat(str(fields.get("created"))[:10])
                except ValueError:
                    continue
            else:
                c_date = created_dt.date()
            if start_date is not None and c_date < start_date:
                continue
            if end_date is not None and c_date > end_date:
                continue

        seen_keys.add(norm_key)
        all_keys.append(raw_key)
        bucket = _normalize_issue_type_bucket(itype_name, itype.get("id", ""))
        if bucket == "bug":
            bug_keys.append(raw_key)
        elif bucket == "verbesserung":
            verbesserung_keys.append(raw_key)
            refinement_keys.append(raw_key)
        elif bucket == "feature":
            feature_keys.append(raw_key)
            refinement_keys.append(raw_key)
        else:
            other_keys.append(raw_key)

    return {
        "total": len(all_keys),
        "issue_keys": all_keys,
        "bugs_count": len(bug_keys),
        "bug_keys": bug_keys,
        "refinements_count": len(refinement_keys),
        "refinement_keys": refinement_keys,
        "verbesserung_count": len(verbesserung_keys),
        "verbesserung_keys": verbesserung_keys,
        "feature_count": len(feature_keys),
        "feature_keys": feature_keys,
        "other_count": len(other_keys),
        "other_keys": other_keys,
        "excluded_from_single_ticket_escape_buckets": True,
    }


def collect_po_review_yield_and_continuous_stats(
    reviewed_scope_issues,
    accepted_issues,
    po_acceptance_split,
    followup_issue_types_by_key=None,
    followup_issues=None,
    beifang_issues=None,
    include_beifang_from_parent_links=True,
    start_date=None,
    end_date=None,
):
    """
    Compute unified PO review yield (direct po-review-followup tickets, Beifang review-beifang/10039
    tickets, and outright rejections) alongside continuous per-ticket PO review counts without
    polluting single-ticket po_acceptance_split buckets (Rule 3.1.4).
    """
    has_bounds = start_date is not None or end_date is not None
    followup_types = followup_issue_types_by_key or {}

    # 1. Direct po-review-followup tickets (linked from accepted issues + in-window created follow-ups)
    fu_all_keys = []
    fu_bug_keys = []
    fu_verbesserung_keys = []
    fu_feature_keys = []
    fu_refinement_keys = []
    fu_other_keys = []
    seen_fu = set()

    def _add_followup(raw_key, itype_name, itype_id=""):
        k = str(raw_key or "").strip()
        if not k:
            return
        uk = k.upper()
        if uk in seen_fu:
            return
        seen_fu.add(uk)
        fu_all_keys.append(k)
        bucket = _normalize_issue_type_bucket(itype_name, itype_id)
        if bucket == "bug":
            fu_bug_keys.append(k)
        elif bucket == "verbesserung":
            fu_verbesserung_keys.append(k)
            fu_refinement_keys.append(k)
        elif bucket == "feature":
            fu_feature_keys.append(k)
            fu_refinement_keys.append(k)
        else:
            fu_other_keys.append(k)

    for iss in (accepted_issues or []):
        for other_key, other_type in _iter_issue_followup_targets(iss, followup_issue_types_by_key):
            _add_followup(other_key, other_type)

    for iss in (followup_issues or []):
        if not isinstance(iss, dict):
            continue
        raw_key = str(iss.get("key") or "").strip()
        if not raw_key:
            continue
        fields = iss.get("fields") or {}
        if has_bounds:
            raw_created = fields.get("created")
            if not raw_created:
                continue
            created_dt = _parse_iso_datetime(str(raw_created))
            if created_dt is None:
                try:
                    c_date = datetime.date.fromisoformat(str(raw_created)[:10])
                except ValueError:
                    continue
            else:
                c_date = created_dt.date()
            if start_date is not None and c_date < start_date:
                continue
            if end_date is not None and c_date > end_date:
                continue
        itype = fields.get("issuetype") or {}
        _add_followup(raw_key, itype.get("name") or followup_types.get(raw_key, ""), itype.get("id", ""))

    # 2. Beifang yield (strictly excluded from single-ticket escape buckets)
    merged_beifang = list(beifang_issues or [])
    if include_beifang_from_parent_links:
        for stub in _extract_beifang_stubs_from_parent_issues(reviewed_scope_issues):
            tagged = dict(stub)
            tagged["_from_beifang_inward_link"] = True
            merged_beifang.append(tagged)
    beifang_yield = classify_beifang_yield(
        merged_beifang,
        start_date=start_date,
        end_date=end_date,
        require_beifang_marker=True,
    )

    # 3. Outright rejections & continuous per-ticket PO review counts across deduplicated scope
    accepted_keys_upper = {
        str((iss or {}).get("key") or "").strip().upper()
        for iss in (accepted_issues or [])
        if (iss or {}).get("key")
    }
    rejection_keys = []
    reviewed_keys = []
    accepted_reviewed_keys = []
    non_accepted_reviewed_keys = []
    seen_scope = set()

    for iss in (reviewed_scope_issues or []):
        if not isinstance(iss, dict):
            continue
        raw_key = str(iss.get("key") or "").strip()
        if not raw_key:
            continue
        uk = raw_key.upper()
        if uk in seen_scope:
            continue
        seen_scope.add(uk)
        fields = iss.get("fields") or {}
        itype = fields.get("issuetype") or {}
        if itype.get("subtask") is True:
            continue
        if str(itype.get("name") or "").strip().lower() in ("sub-task", "subtask", "unteraufgabe", "epic"):
            continue
        if is_ceremony_retro_ticket(iss):
            continue

        if is_po_rejection_issue(iss, start_date=start_date, end_date=end_date):
            rejection_keys.append(raw_key)

        if has_po_review_comment(iss, start_date=start_date, end_date=end_date):
            reviewed_keys.append(raw_key)
            if uk in accepted_keys_upper:
                accepted_reviewed_keys.append(raw_key)
            else:
                non_accepted_reviewed_keys.append(raw_key)

    yield_unique_keys = {
        k.upper() for k in (fu_all_keys + beifang_yield["issue_keys"] + rejection_keys)
    }
    po_split = po_acceptance_split or {}
    po_review_yield = {
        "direct_followups": {
            "total": len(fu_all_keys),
            "issue_keys": fu_all_keys,
            "bugs_count": len(fu_bug_keys),
            "bug_keys": fu_bug_keys,
            "refinements_count": len(fu_refinement_keys),
            "refinement_keys": fu_refinement_keys,
            "verbesserung_count": len(fu_verbesserung_keys),
            "verbesserung_keys": fu_verbesserung_keys,
            "feature_count": len(fu_feature_keys),
            "feature_keys": fu_feature_keys,
            "other_count": len(fu_other_keys),
            "other_keys": fu_other_keys,
            "with_refinement_parents_count": int(po_split.get("accepted_with_refinement", 0) or 0),
            "with_po_bug_followup_parents_count": int(po_split.get("accepted_with_bug_escape", 0) or 0),
        },
        "beifang": beifang_yield,
        "outright_rejections": {
            "count": len(rejection_keys),
            "issue_keys": rejection_keys,
        },
        "total_yield_tickets": len(yield_unique_keys),
        "total_bugs_surfaced": len(fu_bug_keys) + beifang_yield["bugs_count"],
        "total_refinements_surfaced": len(fu_refinement_keys) + beifang_yield["refinements_count"],
    }
    continuous_po_reviews = {
        "individually_reviewed_tickets_count": len(reviewed_keys),
        "individually_reviewed_ticket_keys": reviewed_keys,
        "accepted_with_po_comment_count": len(accepted_reviewed_keys),
        "non_accepted_with_po_comment_count": len(non_accepted_reviewed_keys),
        "sup10_oversight_active": len(accepted_reviewed_keys) >= 1,
        "sup10_oversight_mode": "ASYNC_ACTIVE" if len(accepted_reviewed_keys) >= 1 else "NONE",
        "weekly_session_source": "po_sessions.jsonl",
        "note": (
            "Weekly PO Decision Session minutes (po_sessions.jsonl) measure only the weekly baseline "
            "decision session and exclude continuous individual per-ticket PO reviews conducted across the week."
        ),
    }
    return po_review_yield, continuous_po_reviews


def _iter_issue_followup_targets(issue, followup_issue_types_by_key=None):
    """
    Yield (other_key, normalized_issue_type) for PO-review follow-up links on an accepted issue,
    recognizing dedicated 'Follow-up' links and legacy 'Relates'+'po-review-followup' while ignoring
    'Beifang' and 'review-beifang'-only links.
    """
    followup_types = followup_issue_types_by_key or {}
    fields = (issue or {}).get("fields") or {}
    for lk in (fields.get("issuelinks") or []):
        link_type_name = str((lk.get("type") or {}).get("name") or "").strip().lower()
        if link_type_name == "beifang":
            continue
        is_explicit_followup_link = link_type_name == "follow-up"
        if is_explicit_followup_link:
            # Jira Cloud Follow-up (10038): reviewed issue displays "has follow-up <inwardIssue>".
            # If only outwardIssue is present, this issue itself is the follow-up pointing to its parent.
            other = lk.get("inwardIssue") or {}
        else:
            other = lk.get("outwardIssue") or lk.get("inwardIssue") or {}
        other_key = other.get("key")
        if not other_key:
            continue
        other_fields = other.get("fields") or {}
        other_labels = {str(lbl).strip().lower() for lbl in (other_fields.get("labels") or [])}
        if "review-beifang" in other_labels and "po-review-followup" not in other_labels:
            continue
        if not is_explicit_followup_link and followup_issue_types_by_key is not None and other_key not in followup_types:
            continue
        other_type = (
            followup_types.get(other_key)
            or (other_fields.get("issuetype") or {}).get("name", "")
        ).strip().lower()
        yield other_key, other_type


def collect_po_review_bug_followup_details(accepted_issues, followup_issue_types_by_key=None):
    """
    Return exact parent ticket keys and linked PO-review Bug follow-up keys for accepted issues
    counted in po_acceptance_split.accepted_with_bug_escape (ATT-10128 / C49-08 reconciliation).
    """
    parent_keys = []
    bug_keys = []
    seen_bugs = set()
    for issue in accepted_issues:
        has_bug = False
        for other_key, other_type in _iter_issue_followup_targets(issue, followup_issue_types_by_key):
            if other_type == "bug":
                has_bug = True
                if other_key not in seen_bugs:
                    seen_bugs.add(other_key)
                    bug_keys.append(other_key)
        if has_bug and issue.get("key"):
            parent_keys.append(issue["key"])
    return {
        "parent_keys": parent_keys,
        "bug_keys": bug_keys,
    }


def classify_po_acceptance_buckets(accepted_issues, followup_issue_types_by_key=None):
    """
    Split PO-accepted ('Erledigt'/terminal) issues into 3 truthful buckets based on linked
    PO review follow-ups (dedicated Jira 'Follow-up' link type 10038 where inwardIssue is the
    follow-up, OR legacy 'Relates' + label 'po-review-followup') while explicitly ignoring
    'Beifang' links (type.name == 'Beifang' or 'review-beifang'-only without 'po-review-followup')
    AND measure persisted '[PO Review Comment]' coverage:
      - clean_accepted: 0 linked follow-up issues
      - accepted_with_refinement: >= 1 linked Verbesserung/Feature follow-up and 0 linked Bug follow-ups
      - accepted_with_bug_escape: >= 1 linked Bug follow-up (true PO-caught implementation escape)
      - with_po_comment / po_comment_coverage_percent: accepted tickets with recorded PO review comment
    """
    total = len(accepted_issues)
    buckets = {
        "total_accepted": total,
        "clean_accepted": 0,
        "accepted_with_refinement": 0,
        "accepted_with_bug_escape": 0,
        "with_po_comment": 0,
        "po_comment_coverage_percent": None,
    }
    for issue in accepted_issues:
        if has_po_review_comment(issue):
            buckets["with_po_comment"] += 1
        linked_bug = False
        linked_refinement = False
        for _other_key, other_type in _iter_issue_followup_targets(issue, followup_issue_types_by_key):
            if other_type == "bug":
                linked_bug = True
            elif other_type in ("verbesserung", "improvement", "feature"):
                linked_refinement = True
        if linked_bug:
            buckets["accepted_with_bug_escape"] += 1
        elif linked_refinement:
            buckets["accepted_with_refinement"] += 1
        else:
            buckets["clean_accepted"] += 1

    if total > 0:
        buckets["po_comment_coverage_percent"] = round((buckets["with_po_comment"] / total) * 100.0, 1)
    return buckets


def _compute_gate_and_swiss_cheese_metrics(gate_data):
    """
    Compute Gate 1-6 FTPRs, active-layer Swiss Cheese escape rates, and cumulative escape
    product from raw per-gate counts. Retired/null-sample gates (total == 0) emit None for
    both ftpr_percent and escape_rate_p and are excluded from downstream Stage 6 bounce
    attribution and the cumulative escape product (ATT-10128 / C49-08).
    """
    total_evaluated_subtasks = sum(gate_data[g]["total"] for g in range(1, 6))
    total_unverified_subtasks = sum(gate_data[g]["unverified"] for g in range(1, 6))
    total_passed_first_time = sum(gate_data[g]["passed_first_time"] for g in range(1, 6))

    gates_1_to_5_ftpr = (
        round((total_passed_first_time / total_evaluated_subtasks) * 100.0, 1)
        if total_evaluated_subtasks > 0 else None
    )

    total_evaluated_e2e = sum(gate_data[g]["total"] for g in range(1, 7))
    total_passed_first_time_e2e = sum(gate_data[g]["passed_first_time"] for g in range(1, 7))
    end_to_end_ftpr = (
        round((total_passed_first_time_e2e / total_evaluated_e2e) * 100.0, 1)
        if total_evaluated_e2e > 0 else None
    )

    tot3 = gate_data[3]["total"]
    pft3 = gate_data[3]["passed_first_time"]
    gate_3_ftpr = round((pft3 / tot3) * 100.0, 1) if tot3 > 0 else None
    gates_1245_active = any(gate_data[g]["total"] > 0 for g in (1, 2, 4, 5))

    tot6 = gate_data[6]["total"]
    pft6 = gate_data[6]["passed_first_time"]
    rev6 = gate_data[6]["revisions"]
    bounces6 = gate_data[6]["bounces"]
    ftpr6 = round((pft6 / tot6) * 100.0, 1) if tot6 > 0 else None
    escape_rate6 = round(1.0 - (ftpr6 / 100.0), 4) if ftpr6 is not None else None

    if not gates_1245_active and tot6 > 0:
        overall_ftpr = end_to_end_ftpr
        overall_ftpr_scope = "active_gates_e2e"
    else:
        overall_ftpr = gates_1_to_5_ftpr
        overall_ftpr_scope = "gates_1_to_5"

    active_upstream_gates = [g for g in (3, 4, 5) if gate_data[g]["total"] > 0]
    downstream_escape_ratio = 0.0
    if bounces6 > 0 and active_upstream_gates:
        base_pop = max(1.0, float(tot6 if tot6 > 0 else total_evaluated_subtasks))
        downstream_escape_ratio = min(
            1.0, round(float(bounces6) / (base_pop * float(len(active_upstream_gates))), 4)
        )
        if downstream_escape_ratio <= 0.0:
            downstream_escape_ratio = 0.05

    gates_summary = {}
    p_layers = []
    active_layers = []
    retired_layers = []
    for g in range(1, 6):
        tot = gate_data[g]["total"]
        pft = gate_data[g]["passed_first_time"]
        rev = gate_data[g]["revisions"]
        unver = gate_data[g]["unverified"]
        is_active = tot > 0
        if is_active:
            ftpr = round((pft / tot) * 100.0, 1)
            escape_rate = round(1.0 - (ftpr / 100.0), 4)
            if g in (3, 4, 5) and bounces6 > 0:
                escape_rate = max(escape_rate, downstream_escape_ratio)
            active_layers.append(f"gate_{g}")
        else:
            ftpr = None
            escape_rate = None
            retired_layers.append(f"gate_{g}")

        p_layers.append(escape_rate)
        gates_summary[f"gate_{g}"] = {
            "name": STAGE_MAP[g]["name"],
            "active": is_active,
            "total_subtasks": tot,
            "passed_first_time": pft,
            "revisions": rev,
            "unverified": unver,
            "ftpr_percent": ftpr,
            "escape_rate_p": escape_rate,
        }

    gate6_active = tot6 > 0
    if gate6_active:
        active_layers.append("gate_6")
    else:
        retired_layers.append("gate_6")

    gates_summary["gate_6"] = {
        "name": STAGE_MAP[6]["name"],
        "active": gate6_active,
        "total_subtasks": tot6,
        "total_tickets": tot6,
        "passed_first_time": pft6,
        "revisions": rev6,
        "bounces": bounces6,
        "unverified": gate_data[6]["unverified"],
        "ftpr_percent": ftpr6,
        "escape_rate_p": escape_rate6,
    }

    active_p_layers = [p for p in p_layers if p is not None] + (
        [escape_rate6] if (gate6_active and escape_rate6 is not None) else []
    )
    if not active_p_layers:
        cumulative_escape_prob = None
    elif any(p <= 0.0 for p in active_p_layers):
        cumulative_escape_prob = 0.0
    else:
        cumulative_escape_prob = 1.0
        for p in active_p_layers:
            cumulative_escape_prob *= p
        cumulative_escape_prob = float(f"{cumulative_escape_prob:.2e}")

    return {
        "overall_ftpr": overall_ftpr,
        "overall_ftpr_scope": overall_ftpr_scope,
        "gate_3_ftpr": gate_3_ftpr,
        "gates_1_to_5_ftpr": gates_1_to_5_ftpr,
        "end_to_end_ftpr": end_to_end_ftpr,
        "total_evaluated_subtasks": total_evaluated_subtasks,
        "total_unverified_subtasks": total_unverified_subtasks,
        "total_evaluated_e2e": total_evaluated_e2e,
        "gates_summary": gates_summary,
        "swiss_cheese": {
            "p1_analysis_escape": p_layers[0],
            "p2_req_test_spec_escape": p_layers[1],
            "p3_impl_plan_escape": p_layers[2],
            "p4_implementation_escape": p_layers[3],
            "p5_test_verification_escape": p_layers[4],
            "p6_final_review_agent_escape": escape_rate6,
            "active_layers": active_layers,
            "retired_or_inactive_layers": retired_layers,
            "theoretical_cumulative_escape_prob": cumulative_escape_prob,
        },
        "rev6": rev6,
        "bounces6": bounces6,
    }


def recompute_process_metrics_record(record):
    """
    Deterministically recompute derived Gate FTPR and Swiss Cheese fields on an existing
    process_metrics.jsonl record from its stored raw per-gate counts (ATT-10128 / C49-08).
    """
    qg = (record or {}).get("quality_gates") or {}
    gates = qg.get("gates") or {}
    gate_data = {}
    for g in range(1, 7):
        info = gates.get(f"gate_{g}") or {}
        gate_data[g] = {
            "total": int(info.get("total_subtasks", info.get("total_tickets", 0)) or 0),
            "passed_first_time": int(info.get("passed_first_time", 0) or 0),
            "revisions": int(info.get("revisions", 0) or 0),
            "bounces": int(info.get("bounces", 0) or 0),
            "unverified": int(info.get("unverified", 0) or 0),
        }
    computed = _compute_gate_and_swiss_cheese_metrics(gate_data)
    qg["overall_ftpr_percent"] = computed["overall_ftpr"]
    qg["overall_ftpr_scope"] = computed["overall_ftpr_scope"]
    qg["gate_3_ftpr_percent"] = computed["gate_3_ftpr"]
    qg["gates_1_to_5_ftpr_percent"] = computed["gates_1_to_5_ftpr"]
    qg["end_to_end_ftpr_percent"] = computed["end_to_end_ftpr"]
    qg["total_subtasks_evaluated"] = computed["total_evaluated_subtasks"]
    qg["total_e2e_evaluated"] = computed["total_evaluated_e2e"]
    qg["total_unverified_subtasks"] = computed["total_unverified_subtasks"]
    qg["gates"] = computed["gates_summary"]
    qg["swiss_cheese"] = computed["swiss_cheese"]
    record["quality_gates"] = qg
    return record


def parse_sprint_gate_metrics(
    parent_issues,
    sprint_info,
    history=None,
    now=None,
    repo_root=None,
    followup_issue_types_by_key=None,
    beifang_issues=None,
):
    """
    Calculates PA 4.1 Quantitative Process Metrics from a list of parent issues and their subtasks.
    Each parent issue dict must contain 'fields' with 'summary', 'status', 'priority', 'subtasks',
    and optional customfield story points.
    """
    sprint_id = sprint_info.get("id", 0)
    sprint_name = sprint_info.get("name", "Unknown Sprint")
    if now is None:
        ref_now = datetime.datetime.now(datetime.timezone.utc)
    elif now.tzinfo is None:
        ref_now = now.replace(tzinfo=datetime.timezone.utc)
    else:
        ref_now = now.astimezone(datetime.timezone.utc)

    # 1. Throughput & Story Points
    total_tickets = len(parent_issues)
    completed_tickets = 0
    human_accepted_tickets = 0
    human_accepted_issues = []
    total_sp = 0.0
    completed_sp = 0.0
    risk_counts = {"Low": 0, "Medium": 0, "High": 0, "Highest": 0}

    # Problem trends containers (REQ-PRO-063 / REQ-PRO-121.1)
    total_bugs = 0
    open_bugs = 0
    closed_bugs = 0
    fixed_awaiting_human = 0
    by_severity = {s: 0 for s in SEVERITY_LEVELS}
    open_by_severity = {s: 0 for s in SEVERITY_LEVELS}
    closed_by_severity = {s: 0 for s in SEVERITY_LEVELS}
    awaiting_human_by_severity = {s: 0 for s in SEVERITY_LEVELS}
    open_ages_by_sev = {s: [] for s in SEVERITY_LEVELS}
    by_resolution = {"Fixed": 0, "Rejected": 0, "Duplicate": 0, "Cannot Reproduce": 0, "Fertig": 0, "Unresolved": 0}

    # Gate statistics containers
    gate_data = {
        g: {"total": 0, "passed_first_time": 0, "revisions": 0, "bounces": 0, "unverified": 0}
        for g in range(1, 7)
    }

    for issue in parent_issues:
        fields = issue.get("fields", {})
        status_name = fields.get("status", {}).get("name", "").lower()
        is_human_accepted = status_name in TERMINAL_CLOSED_STATUSES
        # ATT-9848: Exclude unmerged 'Final Review (Agent)' WIP from completed throughput/velocity.
        is_completed = is_human_accepted or status_name in ("final review (human)", "final review")

        if is_completed:
            completed_tickets += 1
        if is_human_accepted:
            human_accepted_tickets += 1
            human_accepted_issues.append(issue)

        # Story points
        sp_val = fields.get("customfield_10016") or fields.get("customfield_10026") or fields.get("story_points")
        try:
            sp_num = float(sp_val) if sp_val is not None else 0.0
            total_sp += sp_num
            if is_completed:
                completed_sp += sp_num
        except (ValueError, TypeError):
            pass

        # Multi-signal risk distribution (REQ-PRO-128.3)
        priority_name = (fields.get("priority") or {}).get("name", "Medium")
        risk_bucket = _classify_issue_risk(issue, fields, repo_root=repo_root)
        risk_counts[risk_bucket] += 1

        # Problem resolution tracking (REQ-PRO-063 / REQ-PRO-121.1)
        itype = fields.get("issuetype", {})
        itype_id = str(itype.get("id", ""))
        itype_name = itype.get("name", "").lower()
        is_bug = itype_id == "10006" or itype_name in ("bug", "fehler")
        if is_bug:
            total_bugs += 1
            labels = fields.get("labels", []) or []
            norm_labels = [str(l).strip().lower() for l in labels]

            res_field = fields.get("resolution")
            jira_res_name = ""
            if isinstance(res_field, dict):
                jira_res_name = str(res_field.get("name", "") or "").strip()
            elif isinstance(res_field, str):
                jira_res_name = res_field.strip()

            label_res_name = None
            for nl in norm_labels:
                if nl in NON_FIX_RESOLUTION_LABELS:
                    label_res_name = NON_FIX_RESOLUTION_LABELS[nl]
                    break
                if nl == "resolution-fixed":
                    label_res_name = "Fixed"
                    break

            is_terminal_status = status_name in TERMINAL_CLOSED_STATUSES
            is_awaiting_human_status = status_name in ("final review (human)", "final review")
            is_bug_closed = is_terminal_status or (label_res_name in ("Rejected", "Duplicate", "Cannot Reproduce")) or (
                bool(jira_res_name) and not is_awaiting_human_status and status_name not in ("zu erledigen", "analysis", "test spec", "implementation plan", "implementation", "test", "in bearbeitung")
            )
            is_bug_awaiting_human = (not is_bug_closed) and is_awaiting_human_status

            if is_bug_closed:
                closed_bugs += 1
            elif is_bug_awaiting_human:
                fixed_awaiting_human += 1
            else:
                open_bugs += 1

            default_terminal_res = "Rejected" if status_name in ("abgelehnt", "rejected") else "Fertig"
            effective_res = label_res_name or jira_res_name or ("Fixed" if is_bug_awaiting_human else (default_terminal_res if is_terminal_status else "Unresolved"))
            if effective_res in by_resolution:
                by_resolution[effective_res] += 1
            else:
                by_resolution["Fixed" if (is_bug_closed or is_bug_awaiting_human) else "Unresolved"] += 1

            detected_sev = None
            for l in labels:
                ll = str(l).strip().lower()
                if ll.startswith("severity-"):
                    cand = ll.replace("severity-", "").capitalize()
                    if cand in by_severity:
                        detected_sev = cand
                        break
                elif ll.capitalize() in by_severity:
                    detected_sev = ll.capitalize()
                    break

            if not detected_sev:
                raw_desc = fields.get("description", "")
                desc = extract_text_from_comment_body(raw_desc) if raw_desc else ""
                m_sev = re.search(r"(?:\*\*Severity\*\*|Severity)\s*:?\s*([A-Za-z]+)", desc, re.I)
                if m_sev:
                    cand = m_sev.group(1).capitalize()
                    if cand in by_severity:
                        detected_sev = cand

            if not detected_sev:
                p_map = {"Highest": "Critical", "High": "Major", "Medium": "Minor", "Low": "Cosmetic", "Lowest": "Cosmetic"}
                detected_sev = p_map.get(priority_name, "Major")

            by_severity[detected_sev] += 1
            if is_bug_closed:
                closed_by_severity[detected_sev] += 1
            elif is_bug_awaiting_human:
                awaiting_human_by_severity[detected_sev] += 1
            else:
                open_by_severity[detected_sev] += 1
                created_dt = _parse_iso_datetime(fields.get("created"))
                if created_dt is not None:
                    age_days = max(0.0, (ref_now - created_dt).total_seconds() / 86400.0)
                    open_ages_by_sev[detected_sev].append(age_days)

        # Inspect parent comments for Stage 6 ('Final Review (Agent)') verdicts
        parent_comments = issue.get("comments", []) or fields.get("comment", {}).get("comments", [])
        fr_verdicts = parse_final_review_agent_verdicts_from_comments(parent_comments)
        if fr_verdicts:
            gate_data[6]["total"] += 1
            bounce_cnt = sum(1 for v in fr_verdicts if v in ("BOUNCE", "ESCALATED"))
            gate_data[6]["bounces"] += bounce_cnt
            if fr_verdicts[0] == "PASS":
                gate_data[6]["passed_first_time"] += 1
            else:
                gate_data[6]["revisions"] += 1

        # Inspect subtasks
        subtasks = fields.get("subtasks", [])
        for st in subtasks:
            st_summary = st.get("fields", {}).get("summary", "")
            g_num = identify_gate_number(st_summary)
            if not g_num:
                continue

            comments = st.get("comments", []) or st.get("fields", {}).get("comment", {}).get("comments", [])
            verdicts = parse_verdicts_from_comments(comments)

            if not verdicts:
                # If subtask is marked Erledigt with no explicit revision comments:
                # REQ-PRO-092.3: do NOT count as passed_first_time. Track as unverified!
                st_status = st.get("fields", {}).get("status", {}).get("name", "").lower()
                if st_status in TERMINAL_CLOSED_STATUSES:
                    gate_data[g_num]["unverified"] += 1
                continue

            gate_data[g_num]["total"] += 1
            if verdicts[0] == "PASS":
                gate_data[g_num]["passed_first_time"] += 1
            else:
                gate_data[g_num]["revisions"] += 1

    # 2. Compute FTPR and Swiss Cheese Layer Escape Rates across active layers
    computed = _compute_gate_and_swiss_cheese_metrics(gate_data)
    overall_ftpr = computed["overall_ftpr"]
    overall_ftpr_scope = computed["overall_ftpr_scope"]
    gate_3_ftpr = computed["gate_3_ftpr"]
    gates_1_to_5_ftpr = computed["gates_1_to_5_ftpr"]
    end_to_end_ftpr = computed["end_to_end_ftpr"]
    total_evaluated_subtasks = computed["total_evaluated_subtasks"]
    total_unverified_subtasks = computed["total_unverified_subtasks"]
    total_evaluated_e2e = computed["total_evaluated_e2e"]
    gates_summary = computed["gates_summary"]
    swiss_cheese = computed["swiss_cheese"]
    rev6 = computed["rev6"]
    bounces6 = computed["bounces6"]

    # Truthful Human Acceptance Rate + 3-way follow-up & PO comment coverage breakdown
    human_acceptance_rate = (
        round((human_accepted_tickets / total_tickets) * 100.0, 1)
        if total_tickets > 0 else 0.0
    )
    po_acceptance_split = classify_po_acceptance_buckets(
        human_accepted_issues,
        followup_issue_types_by_key=followup_issue_types_by_key,
    )
    po_review_yield, continuous_po_reviews = collect_po_review_yield_and_continuous_stats(
        reviewed_scope_issues=parent_issues,
        accepted_issues=human_accepted_issues,
        po_acceptance_split=po_acceptance_split,
        followup_issue_types_by_key=followup_issue_types_by_key,
        beifang_issues=beifang_issues,
        include_beifang_from_parent_links=True,
    )

    resolved_bug_count = closed_bugs + fixed_awaiting_human
    resolution_rate = (
        round((resolved_bug_count / total_bugs) * 100.0, 1)
        if total_bugs > 0 else 100.0
    )
    open_bug_age_days = _summarize_bug_ages(open_ages_by_sev)

    # REQ-PRO-092.5 / REQ-PRO-122.4: Metric Plausibility Warning Thresholds (Gates 1-5 only; never masked by Gate 6)
    plausibility_warnings = []
    total_revisions_gates_1_to_5 = sum(gate_data[g]["revisions"] for g in range(1, 6))
    if total_evaluated_subtasks >= 20 and gates_1_to_5_ftpr is not None and gates_1_to_5_ftpr >= 100.0 and total_revisions_gates_1_to_5 == 0:
        gate6_note = (
            f" (despite {rev6} Gate 6 revisions and {bounces6} bounces)"
            if (rev6 > 0 or bounces6 > 0) else ""
        )
        plausibility_warnings.append(
            f"PA 4.1 Plausibility Warning: Gate 1-5 first-time pass rate is 100.0% across {total_evaluated_subtasks} subtasks without revisions{gate6_note}, indicating potential gate discrimination blind spots."
        )

    metrics = {
        "process_version": ACTIVE_PROCESS_VERSION,
        "sprint_id": sprint_id,
        "sprint_name": sprint_name,
        "recorded_at": ref_now.isoformat(),
        "throughput": {
            "total_tickets": total_tickets,
            "completed_tickets": completed_tickets,
            "completion_rate_percent": round((completed_tickets / total_tickets) * 100.0, 1) if total_tickets > 0 else 0.0,
            "total_story_points": total_sp,
            "completed_story_points": completed_sp,
        },
        "risk_distribution": risk_counts,
        "problem_trends": {
            "total_bugs": total_bugs,
            "open_bugs": open_bugs,
            "closed_bugs": closed_bugs,
            "fixed_awaiting_human": fixed_awaiting_human,
            "resolution_rate_percent": resolution_rate,
            "by_severity": by_severity,
            "open_by_severity": open_by_severity,
            "closed_by_severity": closed_by_severity,
            "awaiting_human_by_severity": awaiting_human_by_severity,
            "by_resolution": by_resolution,
            "open_bug_age_days": open_bug_age_days,
        },
        "quality_gates": {
            "overall_ftpr_percent": overall_ftpr,
            "overall_ftpr_scope": overall_ftpr_scope,
            "gate_3_ftpr_percent": gate_3_ftpr,
            "gates_1_to_5_ftpr_percent": gates_1_to_5_ftpr,
            "end_to_end_ftpr_percent": end_to_end_ftpr,
            "total_subtasks_evaluated": total_evaluated_subtasks,
            "total_e2e_evaluated": total_evaluated_e2e,
            "total_unverified_subtasks": total_unverified_subtasks,
            "gates": gates_summary,
            "swiss_cheese": swiss_cheese,
            "human_acceptance_rate_percent": human_acceptance_rate,
            "human_accepted_tickets": human_accepted_tickets,
            "po_acceptance_split": po_acceptance_split,
            "po_review_yield": po_review_yield,
            "continuous_po_reviews": continuous_po_reviews,
        },
        "plausibility_warnings": plausibility_warnings,
    }
    if history is not None:
        metrics["problem_trends"]["bug_trend_history"] = _build_bug_trend_history(metrics, history=history)

    if collect_baseline_metrics is not None:
        sa_metrics = collect_baseline_metrics(repo_root=repo_root, history=history)
        if sa_metrics is not None:
            metrics["static_analysis"] = sa_metrics

    ref_date = ref_now.date()
    sprint_iso_week = _derive_sprint_iso_week(sprint_name, ref_date)
    async_acc_cnt = int((continuous_po_reviews or {}).get("accepted_with_po_comment_count") or 0)
    async_active_weeks = {sprint_iso_week} if async_acc_cnt >= 1 else None
    open_po_devs = _read_open_po_deviations_for_metrics(
        repo_root=repo_root,
        today=(ref_date if now is not None else None),
        async_active_weeks=async_active_weeks,
    )
    if open_po_devs:
        metrics["open_po_deviations"] = open_po_devs
    po_absence = _read_active_po_absence_for_metrics(
        repo_root=repo_root,
        target_date=ref_date,
        iso_week=sprint_iso_week,
    )
    if po_absence is not None:
        metrics["po_absence"] = po_absence
        metrics["po_oversight_status"] = "ASYNC_ACTIVE" if async_acc_cnt >= 1 else "PLANNED_ABSENCE"
    elif async_acc_cnt >= 1:
        metrics["po_oversight_status"] = "ASYNC_ACTIVE"

    schedule_timebox = evaluate_schicht_timebox(sprint_name, recorded_at=ref_now)
    if schedule_timebox is not None:
        metrics["schedule_timebox"] = schedule_timebox

    metrics["advisory_health_signals"] = evaluate_advisory_efficiency_signals(metrics)

    return metrics


def _derive_sprint_iso_week(sprint_name, fallback_date):
    m = re.match(r"^(20\d{2})-(\d{2})-(\d{2})\b", str(sprint_name or "").strip())
    if m:
        try:
            d = datetime.date(int(m.group(1)), int(m.group(2)), int(m.group(3)))
            y, kw, _ = d.isocalendar()
            return f"{y}-KW{kw:02d}"
        except ValueError:
            pass
    y, kw, _ = fallback_date.isocalendar()
    return f"{y}-KW{kw:02d}"


def _read_open_po_deviations_for_metrics(repo_root=None, today=None, async_active_weeks=None):
    """Delegates open weekly PO session deviation surfacing to po_weekly_session (ATT-9516 / AC 3, ATT-10665)."""
    if not repo_root:
        return []
    reviews_dir = os.path.join(repo_root, "docs", "engineering", "reviews")
    sessions_path = os.path.join(reviews_dir, "po_sessions.jsonl")
    try:
        import po_weekly_session
    except ImportError:
        return []
    return po_weekly_session.collect_open_review_deviations(
        po_sessions_path=sessions_path,
        reviews_dir=reviews_dir,
        today=today,
        async_active_weeks=async_active_weeks,
    )


def _read_active_po_absence_for_metrics(repo_root=None, target_date=None, iso_week=None):
    """Checks whether an explicit PLANNED_ABSENCE (PO_AWAY) window covers target_date / iso_week (ATT-10665)."""
    if not repo_root:
        return None
    sessions_path = os.path.join(repo_root, "docs", "engineering", "reviews", "po_sessions.jsonl")
    if not os.path.isfile(sessions_path):
        return None
    try:
        import po_weekly_session
    except ImportError:
        return None
    if target_date is not None:
        active = po_weekly_session.get_active_po_absence(target_date=target_date, po_sessions_path=sessions_path)
        if active is not None:
            return active
    if iso_week:
        return po_weekly_session.get_po_absence_for_iso_week(iso_week, po_sessions_path=sessions_path)
    return None


def _compute_percentage_spc_bounds(values, sample_sizes=None):
    """
    Computes bounded [0.0, 100.0] SPC limits for percentage metrics.
    Uses binomial p-chart bounds when valid sample denominators are present;
    otherwise clamps normal mu +/- 2*sigma limits to [0.0, 100.0].
    """
    n_sprints = len(values)
    mu = sum(values) / n_sprints
    if n_sprints >= 2:
        variance = sum((x - mu) ** 2 for x in values) / (n_sprints - 1)
        sigma = math.sqrt(variance)
    else:
        sigma = 0.0

    if sample_sizes and len(sample_sizes) == n_sprints and all(isinstance(s, (int, float)) and s > 0 for s in sample_sizes):
        total_denom = sum(sample_sizes)
        p_bar = min(1.0, max(0.0, sum((v / 100.0) * s for v, s in zip(values, sample_sizes)) / total_denom))
        n_bar = total_denom / n_sprints
        se_pct = 100.0 * math.sqrt((p_bar * (1.0 - p_bar)) / n_bar)
        center = p_bar * 100.0
        ucl = round(min(100.0, max(0.0, center + 2.0 * se_pct)), 2)
        lcl = round(max(0.0, min(100.0, center - 2.0 * se_pct)), 2)
        return round(center, 2), round(sigma, 2), lcl, ucl, "p_chart"

    ucl = round(min(100.0, max(0.0, mu + 2.0 * sigma)), 2)
    lcl = round(max(0.0, min(100.0, mu - 2.0 * sigma)), 2)
    return round(mu, 2), round(sigma, 2), lcl, ucl, "clamped_normal"


def _extract_e2e_subtasks_denom(metrics_record):
    """Extract total evaluated Gates 1-6 sample count for End-to-End FTPR p-chart weighting."""
    qg = metrics_record.get("quality_gates", {})
    if qg.get("total_e2e_evaluated") is not None:
        return qg.get("total_e2e_evaluated")
    g1_5 = qg.get("total_subtasks_evaluated")
    g6 = (qg.get("gates") or {}).get("gate_6", {}).get("total_subtasks")
    if g1_5 is not None or g6 is not None:
        return (g1_5 or 0) + (g6 or 0)
    return None


def calculate_spc_limits(history, current_metrics=None):
    """
    PA 4.2 Statistical Process Control [Target / Not Yet Claimed]:
    Partitions history by process_version so baseline changes reset control bands,
    computes binomial p-chart / [0, 100]-clamped bounds for percentage metrics,
    suppresses false Special Cause alerts when Gate FTPR sample size n < 8 (ATT-9848),
    and flags Special Cause Variations when current_metrics falls out of control.
    """
    if not history:
        return {"has_history": False, "warnings": [], "info_notes": [], "limits": {}}

    if current_metrics is not None:
        target_version = current_metrics.get("process_version", "legacy")
    else:
        target_version = history[-1].get("process_version", "legacy")

    filtered_history = [
        h for h in history
        if h.get("process_version", "legacy") == target_version
    ]
    if not filtered_history:
        return {
            "has_history": False,
            "baseline_reset": True,
            "process_version": target_version,
            "sample_size": 0,
            "limits": {},
            "warnings": [],
            "info_notes": [],
        }

    keys_to_track = [
        (
            "overall_ftpr",
            lambda m: m.get("quality_gates", {}).get("overall_ftpr_percent"),
            lambda m: (
                m.get("quality_gates", {}).get("total_e2e_evaluated")
                if m.get("quality_gates", {}).get("overall_ftpr_scope") == "active_gates_e2e"
                else m.get("quality_gates", {}).get("total_subtasks_evaluated")
            ),
            True,
        ),
        (
            "end_to_end_ftpr",
            lambda m: m.get("quality_gates", {}).get("end_to_end_ftpr_percent"),
            _extract_e2e_subtasks_denom,
            True,
        ),
        (
            "human_acceptance",
            lambda m: m.get("quality_gates", {}).get("human_acceptance_rate_percent"),
            lambda m: m.get("throughput", {}).get("total_tickets"),
            True,
        ),
        (
            "completed_tickets",
            lambda m: m.get("throughput", {}).get("completed_tickets", 0),
            None,
            False,
        ),
        (
            "completed_sp",
            lambda m: m.get("throughput", {}).get("completed_story_points", 0.0),
            None,
            False,
        ),
    ]

    spc_results = {}
    warnings = []
    info_notes = []

    for name, extractor, denom_extractor, is_pct in keys_to_track:
        paired = [
            (extractor(h), denom_extractor(h) if denom_extractor else None)
            for h in filtered_history
            if extractor(h) is not None
        ]
        n = len(paired)
        if n < 1:
            continue
        values = [p[0] for p in paired]
        denoms = [p[1] for p in paired] if denom_extractor else None

        if is_pct:
            mu_r, sigma_r, lcl, ucl, method = _compute_percentage_spc_bounds(values, sample_sizes=denoms)
            spc_results[name] = {
                "n": n,
                "mu": mu_r,
                "sigma": sigma_r,
                "ucl": ucl,
                "lcl": lcl,
                "method": method,
            }
        else:
            mu = sum(values) / n
            if n >= 2:
                variance = sum((x - mu) ** 2 for x in values) / (n - 1)
                sigma = math.sqrt(variance)
            else:
                sigma = 0.0
            mu_r = round(mu, 2)
            sigma_r = round(sigma, 2)
            ucl = round(mu + 2 * sigma, 2)
            lcl = round(max(0.0, mu - 2 * sigma), 2)
            spc_results[name] = {
                "n": n,
                "mu": mu_r,
                "sigma": sigma_r,
                "ucl": ucl,
                "lcl": lcl,
            }

        if current_metrics:
            curr_val = extractor(current_metrics)
            if curr_val is not None:
                # For rates (FTPR, acceptance), dropping below LCL is an alert
                if is_pct:
                    curr_denom = denom_extractor(current_metrics) if denom_extractor else None
                    is_small_ftpr_sample = (
                        name in ("overall_ftpr", "end_to_end_ftpr")
                        and curr_denom is not None
                        and curr_denom < MIN_SPC_SUBTASK_SAMPLE
                    )
                    if is_small_ftpr_sample:
                        note = f"Insufficient Sample (n={curr_denom})"
                        spc_results[name]["small_sample"] = True
                        spc_results[name]["sample_n"] = curr_denom
                        spc_results[name]["status_note"] = note
                        info_notes.append(
                            f"{name.upper()}: {note} — PA 4.2 Special Cause alert suppressed for n < {MIN_SPC_SUBTASK_SAMPLE}."
                        )
                    elif curr_val < lcl:
                        warnings.append(
                            f"⚠️ PA 4.2 Special Cause Variation on {name.upper()}: "
                            f"{curr_val}% is below Lower Control Limit (LCL: {lcl}%, mu: {round(mu_r, 1)}%, sigma: {round(sigma_r, 1)}%). "
                            "Root-Cause Analysis (RCA) in Retro required."
                        )
                else:
                    if curr_val < lcl or (ucl > 0 and curr_val > ucl * 1.5):
                        warnings.append(
                            f"⚠️ PA 4.2 Variation on {name.upper()}: {curr_val} outside [{lcl}, {ucl}] "
                            f"(mu: {round(mu_r, 1)}, sigma: {round(sigma_r, 1)})."
                        )

    # ASPICE 4.0 Finding M3 / REQ-PRO-107.3: Multi-Sprint 100% FTPR Rubber-Stamping Alert
    if current_metrics and filtered_history:
        curr_ftpr = current_metrics.get("quality_gates", {}).get("overall_ftpr_percent")
        curr_subtasks = current_metrics.get("quality_gates", {}).get("total_subtasks_evaluated", 0)
        if curr_ftpr is not None and curr_ftpr >= 100.0 and curr_subtasks > 0:
            consecutive_100_count = 1
            for hist in reversed(filtered_history):
                h_ftpr = hist.get("quality_gates", {}).get("overall_ftpr_percent")
                h_subtasks = hist.get("quality_gates", {}).get("total_subtasks_evaluated", 0)
                if h_ftpr is not None and h_ftpr >= 100.0 and h_subtasks > 0:
                    consecutive_100_count += 1
                else:
                    break
            if consecutive_100_count >= 2:
                warnings.append(
                    f"⚠️ ASPICE Finding M3 Rubber-Stamping Alert: Consecutive sprints ({consecutive_100_count} >= 2) exhibit 100.0% Gate 1-5 First-Time Pass Rate with zero revisions. Gate discrimination failure detected (GP 2.1.4, GP 2.2.4). Mandatory review calibration required."
                )

    return {
        "has_history": True,
        "process_version": target_version,
        "sample_size": len(filtered_history),
        "limits": spc_results,
        "warnings": warnings,
        "info_notes": info_notes,
    }


def _atomic_write_jsonl(target, raw_lines):
    """Atomically persists JSONL lines via same-dir temp file + flush + os.fsync + os.replace (REQ-PRO-181.4)."""
    import tempfile

    target_path = Path(target)
    target_path.parent.mkdir(parents=True, exist_ok=True)
    tmp_path = None
    try:
        with tempfile.NamedTemporaryFile(
            mode="w",
            encoding="utf-8",
            dir=str(target_path.parent),
            prefix=f".{target_path.name}.",
            suffix=".tmp",
            delete=False,
        ) as tf:
            tmp_path = tf.name
            for line in raw_lines:
                tf.write(line if line.endswith("\n") else line + "\n")
            tf.flush()
            os.fsync(tf.fileno())
        os.replace(tmp_path, str(target_path))
        tmp_path = None
    finally:
        if tmp_path and os.path.exists(tmp_path):
            try:
                os.unlink(tmp_path)
            except OSError:
                pass


def _read_jsonl_entries_preserving_corrupt(target):
    """
    Reads JSONL entries, warning to stderr on malformed lines and preserving them as
    (is_valid, payload_or_raw_line) tuples so rewrites never silently drop data (REQ-PRO-181.4).
    """
    entries = []
    if not target.exists():
        return entries
    with open(target, "r", encoding="utf-8") as f:
        for lineno, line in enumerate(f, 1):
            line_str = line.strip()
            if not line_str:
                continue
            try:
                entries.append((True, json.loads(line_str)))
            except json.JSONDecodeError as exc:
                print(
                    f"Warning: Malformed JSONL line {lineno} in {target} ({exc}); preserving raw line.",
                    file=sys.stderr,
                )
                entries.append((False, line_str))
    return entries


def record_sprint_metrics(metrics_dict, filepath=DEFAULT_METRICS_PATH, repo_root=None):
    """
    Idempotently appends or updates the sprint metrics record in JSON Lines format.
    If a record with the same sprint_id or sprint_name exists, it is updated.
    Writes atomically (temp-file + fsync + os.replace) and warns/preserves malformed lines.
    """
    target = Path(repo_root) / filepath if repo_root else Path(filepath)
    target.parent.mkdir(parents=True, exist_ok=True)

    entries = _read_jsonl_entries_preserving_corrupt(target)
    s_id = metrics_dict.get("sprint_id")
    s_name = metrics_dict.get("sprint_name")

    updated = False
    for idx, (is_valid, item) in enumerate(entries):
        if is_valid and ((s_id and item.get("sprint_id") == s_id) or (s_name and item.get("sprint_name") == s_name)):
            entries[idx] = (True, metrics_dict)
            updated = True
            break

    if not updated:
        entries.append((True, metrics_dict))

    serialized = [
        json.dumps(item, sort_keys=True) if is_valid else item
        for is_valid, item in entries
    ]
    _atomic_write_jsonl(target, serialized)

    action = "Updated" if updated else "Recorded"
    print(f"{action} metrics for Sprint '{s_name}' (ID: {s_id}) in {target}.")
    schedule_tb = metrics_dict.get("schedule_timebox")
    if isinstance(schedule_tb, dict) and schedule_tb.get("is_overrun"):
        print(
            f"⚠️ MAN.3.BP8 Schedule Timebox Deviation: Sprint '{s_name}' "
            f"(+{schedule_tb.get('overrun_minutes')}m past {schedule_tb.get('nominal_end_local')})."
        )
    return True


def load_historical_metrics(filepath=DEFAULT_METRICS_PATH, repo_root=None):
    """Loads all valid historical metrics from the JSONL file, warning on malformed lines."""
    target = Path(repo_root) / filepath if repo_root else Path(filepath)
    if not target.exists():
        return []

    records = []
    with open(target, "r", encoding="utf-8") as f:
        for lineno, line in enumerate(f, 1):
            line_str = line.strip()
            if not line_str:
                continue
            try:
                records.append(json.loads(line_str))
            except json.JSONDecodeError as exc:
                print(
                    f"Warning: Skipping malformed JSONL line {lineno} in {target} ({exc}).",
                    file=sys.stderr,
                )
                continue
    return records


def get_default_schicht_metrics_cache_path():
    """Returns host-local cache path for zero-commit post-ATT-10664 per-Schicht telemetry."""
    return os.path.join(os.path.expanduser("~"), ".cache", "att_schicht_apks", DEFAULT_SCHICHT_METRICS_CACHE_FILENAME)


def resolve_schicht_metrics_cache_path(cache_path=None):
    """Resolves (path, is_explicit) for host-local per-Schicht telemetry cache."""
    if cache_path and str(cache_path).strip():
        return os.path.expanduser(str(cache_path).strip()), True
    env_val = (os.environ.get(SCHICHT_METRICS_CACHE_ENV_VAR) or "").strip()
    if env_val:
        return os.path.expanduser(env_val), True
    return get_default_schicht_metrics_cache_path(), False


def build_lightweight_schicht_metrics_record(
    schicht_name,
    delivered=None,
    delivered_sp=None,
    wip=None,
    develop_sha="",
    tier2_mode="merge-safety",
    tier2_status="PASS",
    archived_453=0,
    sprint_id=None,
    recorded_at=None,
):
    """ATT-11007 / REQ-PRO-197.1: Builds lightweight process_metrics-compatible Schicht telemetry record."""
    s_name = str(schicht_name or "").strip()
    if not s_name:
        raise ValueError("schicht_name cannot be empty")
    deliv_items = [str(x).strip() for x in (delivered or []) if str(x).strip()]
    wip_items = [str(x).strip() for x in (wip or []) if str(x).strip()]
    completed_tickets = len(deliv_items)
    total_tickets = completed_tickets + len(wip_items)
    try:
        completed_sp = round(float(delivered_sp), 1) if delivered_sp is not None and str(delivered_sp).strip() != "" else 0.0
    except (TypeError, ValueError):
        completed_sp = 0.0

    if isinstance(recorded_at, datetime.datetime):
        recorded_utc = (
            recorded_at.replace(tzinfo=datetime.timezone.utc)
            if recorded_at.tzinfo is None
            else recorded_at.astimezone(datetime.timezone.utc)
        )
    elif recorded_at:
        recorded_utc = _parse_iso_datetime(str(recorded_at)) or datetime.datetime.now(datetime.timezone.utc)
    else:
        recorded_utc = datetime.datetime.now(datetime.timezone.utc)

    record = {
        "process_version": ACTIVE_PROCESS_VERSION,
        "telemetry_mode": "lightweight_handoff",
        "sprint_id": int(sprint_id) if sprint_id is not None and str(sprint_id).isdigit() else sprint_id,
        "sprint_name": s_name,
        "recorded_at": recorded_utc.isoformat(),
        "throughput": {
            "total_tickets": total_tickets,
            "completed_tickets": completed_tickets,
            "completion_rate_percent": round(100.0 * completed_tickets / total_tickets, 1) if total_tickets > 0 else 0.0,
            "total_story_points": completed_sp,
            "completed_story_points": completed_sp,
        },
        "quality_gates": {"gates": {}},
        "handoff_meta": {
            "develop_sha": str(develop_sha or "").strip()[:12],
            "tier2_mode": str(tier2_mode or "merge-safety").strip(),
            "tier2_status": str(tier2_status or "PASS").strip(),
            "archived_453": int(archived_453 or 0),
            "delivered_keys": deliv_items,
        },
    }
    schedule_tb = evaluate_schicht_timebox(s_name, recorded_at=recorded_utc)
    if schedule_tb is not None:
        record["schedule_timebox"] = schedule_tb
    return record


def record_lightweight_schicht_metrics(record, cache_path=None):
    """ATT-11007 / REQ-PRO-197.1: Atomically upserts lightweight Schicht telemetry into host-local JSONL cache."""
    resolved_path, _ = resolve_schicht_metrics_cache_path(cache_path)
    target = Path(resolved_path)
    target.parent.mkdir(parents=True, exist_ok=True)
    entries = _read_jsonl_entries_preserving_corrupt(target)
    s_name_key = str(record.get("sprint_name") or "").strip().lower()
    updated = False
    for idx, (is_valid, item) in enumerate(entries):
        if is_valid and str(item.get("sprint_name") or "").strip().lower() == s_name_key:
            entries[idx] = (True, record)
            updated = True
            break
    if not updated:
        entries.append((True, record))
    serialized = [json.dumps(item, sort_keys=True) if is_valid else item for is_valid, item in entries]
    _atomic_write_jsonl(target, serialized)
    return str(target), record


def load_schicht_metrics_cache(cache_path=None):
    """Loads valid lightweight Schicht telemetry records from host-local JSONL cache."""
    resolved_path, _ = resolve_schicht_metrics_cache_path(cache_path)
    return load_historical_metrics(filepath=resolved_path, repo_root=None)


def refresh_human_acceptance_rates(
    fetch_issues_for_sprint_fn,
    filepath=DEFAULT_METRICS_PATH,
    repo_root=None,
    now=None,
    followup_issue_types_by_key=None,
    record_filter=None,
    beifang_issues=None,
):
    """
    ATT-9499 / Finding M15:
    Backfills/refreshes human_acceptance_rate_percent, human_accepted_tickets, and
    po_acceptance_split (clean / refinement / bug-escape + PO comment coverage)
    for historical sprint records in process_metrics.jsonl from terminal Jira statuses
    (including tickets archived into queue 453 / labeled sprint-<SCHICHT>).
    Returns list of dicts summarizing updated sprints.
    """
    target = Path(repo_root) / filepath if repo_root else Path(filepath)
    if not target.exists():
        return []

    entries = _read_jsonl_entries_preserving_corrupt(target)
    records = [item for is_valid, item in entries if is_valid]
    if not records:
        return []

    ref_iso = (
        now.isoformat()
        if isinstance(now, datetime.datetime)
        else datetime.datetime.now(datetime.timezone.utc).isoformat()
    )
    updated_summary = []

    for rec in records:
        if record_filter is not None and not record_filter(rec):
            continue
        s_id = rec.get("sprint_id")
        s_name = rec.get("sprint_name")
        if not s_id and not s_name:
            continue
        issues = fetch_issues_for_sprint_fn(s_id, s_name) or []
        # Exclude subtasks, Epics, Review & Retro ceremony tickets, and Epic container ATT-232
        parent_tickets = []
        seen_keys = set()
        for iss in issues:
            k = iss.get("key")
            if k and k in seen_keys:
                continue
            fields = iss.get("fields", {}) or {}
            itype = fields.get("issuetype") or {}
            itype_name = str(itype.get("name") or "").strip().lower()
            if itype.get("subtask", False) or itype_name in ("sub-task", "subtask", "unteraufgabe", "epic"):
                continue
            if is_ceremony_retro_ticket(iss) or k == "ATT-232":
                continue
            if k:
                seen_keys.add(k)
            parent_tickets.append(iss)

        if not parent_tickets:
            continue

        accepted_issues = []
        for iss in parent_tickets:
            st_name = ((iss.get("fields") or {}).get("status") or {}).get("name", "").strip().lower()
            if st_name in TERMINAL_CLOSED_STATUSES:
                accepted_issues.append(iss)

        accepted = len(accepted_issues)
        total = len(parent_tickets)
        new_rate = round((accepted / total) * 100.0, 1)
        po_split = classify_po_acceptance_buckets(
            accepted_issues,
            followup_issue_types_by_key=followup_issue_types_by_key,
        )
        po_yield, cont_po = collect_po_review_yield_and_continuous_stats(
            reviewed_scope_issues=parent_tickets,
            accepted_issues=accepted_issues,
            po_acceptance_split=po_split,
            followup_issue_types_by_key=followup_issue_types_by_key,
            beifang_issues=beifang_issues,
            include_beifang_from_parent_links=True,
        )
        qg = rec.setdefault("quality_gates", {})
        old_rate = qg.get("human_acceptance_rate_percent")
        qg["human_accepted_tickets"] = accepted
        qg["human_acceptance_rate_percent"] = new_rate
        qg["human_acceptance_sample_size"] = total
        qg["po_acceptance_split"] = po_split
        qg["po_review_yield"] = po_yield
        qg["continuous_po_reviews"] = cont_po
        qg["human_acceptance_refreshed_at"] = ref_iso
        updated_summary.append({
            "sprint_id": s_id,
            "sprint_name": s_name,
            "old_rate": old_rate,
            "new_rate": new_rate,
            "accepted": accepted,
            "total": total,
            "po_acceptance_split": po_split,
            "po_review_yield": po_yield,
            "continuous_po_reviews": cont_po,
        })

    if updated_summary:
        serialized = [
            json.dumps(item, sort_keys=True) if is_valid else item
            for is_valid, item in entries
        ]
        _atomic_write_jsonl(target, serialized)

    return updated_summary


def evaluate_advisory_efficiency_signals(metrics):
    """
    Evaluate non-blocking advisory efficiency health signals (ATT-10666):
      - CommitProd% >= 65.0% (if commit_prod_percent / commits stats present)
      - Tier-A Gate 3 first-pass revision rate < 35.0%
    """
    qg = (metrics or {}).get("quality_gates") or {}
    gates = qg.get("gates") or {}
    g3 = gates.get("gate_3") or {}
    g3_total = int(g3.get("total_subtasks", 0) or 0)
    g3_rev = int(g3.get("revisions", 0) or 0)
    if g3_total > 0:
        gate3_rev_pct = round((g3_rev / g3_total) * 100.0, 1)
    else:
        g3_ftpr = qg.get("gate_3_ftpr_percent")
        gate3_rev_pct = round(100.0 - float(g3_ftpr), 1) if g3_ftpr is not None else None

    raw_commit_prod = (metrics or {}).get("commit_prod_percent")
    if raw_commit_prod is None:
        raw_commit_prod = ((metrics or {}).get("commits") or {}).get("commits_touching_production_code_percent")
    commit_prod_pct = float(raw_commit_prod) if raw_commit_prod is not None else None

    commit_prod_below = commit_prod_pct is not None and commit_prod_pct < ADVISORY_COMMIT_PROD_MIN_PERCENT
    gate3_above = gate3_rev_pct is not None and gate3_rev_pct >= ADVISORY_GATE3_MAX_REVISION_RATE_PERCENT
    warnings = []
    if commit_prod_below:
        warnings.append(
            f"Advisory Efficiency Warning (Non-Blocking): `CommitProd%` is {commit_prod_pct}% "
            f"(< {ADVISORY_COMMIT_PROD_MIN_PERCENT}% target)."
        )
    if gate3_above:
        warnings.append(
            f"Advisory Efficiency Warning (Non-Blocking): Tier-A Gate 3 first-pass revision rate is "
            f"{gate3_rev_pct}% (>= {ADVISORY_GATE3_MAX_REVISION_RATE_PERCENT}% target; {g3_rev}/{g3_total} revisions)."
        )
    return {
        "non_blocking": True,
        "commit_prod_percent": commit_prod_pct,
        "commit_prod_target_min_percent": ADVISORY_COMMIT_PROD_MIN_PERCENT,
        "commit_prod_below_target": commit_prod_below,
        "gate3_revision_rate_percent": gate3_rev_pct,
        "gate3_revision_rate_target_max_percent": ADVISORY_GATE3_MAX_REVISION_RATE_PERCENT,
        "gate3_revision_rate_above_target": gate3_above,
        "warnings": warnings,
    }


def _fmt_pct(val):
    return "N/A" if val is None else f"{val}%"


def _fmt_issue_keys(keys):
    return ", ".join(keys) if keys else "none"


def format_metrics_markdown(metrics, spc=None, history=None):
    """Formats quantitative metrics and SPC analysis into a clean markdown table."""
    s_name = metrics.get("sprint_name", "")
    tp = metrics.get("throughput", {})
    qg = metrics.get("quality_gates", {})
    gates = qg.get("gates", {})
    sc = qg.get("swiss_cheese", {})

    overall_scope = qg.get("overall_ftpr_scope")
    overall_denom = (
        qg.get("total_e2e_evaluated")
        if overall_scope == "active_gates_e2e" and qg.get("total_e2e_evaluated") is not None
        else qg.get("total_subtasks_evaluated")
    )
    overall_unit = "active gate checks" if overall_scope == "active_gates_e2e" else "sub-tasks"
    g3_ftpr = qg.get("gate_3_ftpr_percent")
    if g3_ftpr is None and isinstance(gates.get("gate_3"), dict):
        g3_ftpr = gates["gate_3"].get("ftpr_percent")
    g3_total = (gates.get("gate_3") or {}).get("total_subtasks", 0)

    accepted_suffix = (
        f" ({qg.get('human_accepted_tickets')}/{tp.get('total_tickets')} terminal Erledigt/Done/Closed)"
        if "human_accepted_tickets" in qg else ""
    )
    lines = [
        f"h2. Quantitative Sprint Process Metrics (PA 4.1 & PA 4.2 — Target / Not Yet Claimed) — Sprint {s_name}",
        "",
        "h3. 1. Throughput & Quality Gate First-Time-Pass-Rates (FTPR)",
        f"* *Ticket Throughput*: {tp.get('completed_tickets')}/{tp.get('total_tickets')} tickets ({tp.get('completion_rate_percent')}%) | *Velocity*: {tp.get('completed_story_points')} SP",
        f"* *Overall Gate FTPR*: *{_fmt_pct(qg.get('overall_ftpr_percent'))}* (evaluated across {overall_denom} {overall_unit})",
        *(
            [f"* *Gate 3 FTPR (Tier-A Impl-Plan)*: *{_fmt_pct(g3_ftpr)}* (evaluated across {g3_total} sub-tasks)"]
            if g3_ftpr is not None else []
        ),
        *(
            [f"* *End-to-End Gate FTPR (Gates 1–6)*: *{_fmt_pct(qg.get('end_to_end_ftpr_percent'))}*"]
            if "end_to_end_ftpr_percent" in qg else []
        ),
        f"* *Human Acceptance Rate*: *{_fmt_pct(qg.get('human_acceptance_rate_percent'))}*{accepted_suffix}",
        *(
            [
                f"* *PO Acceptance Breakdown*: Clean={qg['po_acceptance_split'].get('clean_accepted', 0)} | "
                f"Refinement (Verbesserung/Feature)={qg['po_acceptance_split'].get('accepted_with_refinement', 0)} | "
                f"Bug Escape={qg['po_acceptance_split'].get('accepted_with_bug_escape', 0)} | "
                f"PO Comment Coverage={qg['po_acceptance_split'].get('with_po_comment', 0)}/{qg['po_acceptance_split'].get('total_accepted', 0)} "
                f"({_fmt_pct(qg['po_acceptance_split'].get('po_comment_coverage_percent'))})"
            ]
            if isinstance(qg.get("po_acceptance_split"), dict) and qg["po_acceptance_split"].get("total_accepted", 0) > 0
            else []
        ),
        *(
            [
                f"* *PO Review Yield (Follow-Ups, Beifang & Rejections)*: "
                f"Follow-Ups (`po-review-followup`)={qg['po_review_yield']['direct_followups'].get('total', 0)} "
                f"[Bug={qg['po_review_yield']['direct_followups'].get('bugs_count', 0)} ({_fmt_issue_keys(qg['po_review_yield']['direct_followups'].get('bug_keys'))}), "
                f"Verbesserung/Feature={qg['po_review_yield']['direct_followups'].get('refinements_count', 0)} ({_fmt_issue_keys(qg['po_review_yield']['direct_followups'].get('refinement_keys'))}); "
                f"parents: with_refinement={qg['po_review_yield']['direct_followups'].get('with_refinement_parents_count', 0)}, "
                f"with_po_bug_followup={qg['po_review_yield']['direct_followups'].get('with_po_bug_followup_parents_count', 0)}] | "
                f"Beifang (`review-beifang`, excluded from single-ticket escape buckets)={qg['po_review_yield']['beifang'].get('total', 0)} "
                f"[Bug={qg['po_review_yield']['beifang'].get('bugs_count', 0)} ({_fmt_issue_keys(qg['po_review_yield']['beifang'].get('bug_keys'))}), "
                f"Verbesserung/Feature={qg['po_review_yield']['beifang'].get('refinements_count', 0)} ({_fmt_issue_keys(qg['po_review_yield']['beifang'].get('refinement_keys'))})] | "
                f"Outright Rejections={qg['po_review_yield']['outright_rejections'].get('count', 0)} ({_fmt_issue_keys(qg['po_review_yield']['outright_rejections'].get('issue_keys'))})"
            ]
            if isinstance(qg.get("po_review_yield"), dict)
            and (
                qg["po_review_yield"].get("total_yield_tickets", 0) > 0
                or (isinstance(qg.get("po_acceptance_split"), dict) and qg["po_acceptance_split"].get("total_accepted", 0) > 0)
            )
            else []
        ),
        *(
            [
                f"* *Continuous Per-Ticket PO Reviews*: {qg['continuous_po_reviews'].get('individually_reviewed_tickets_count', 0)} "
                f"individually PO-reviewed/commented ticket(s) "
                f"({qg['continuous_po_reviews'].get('accepted_with_po_comment_count', 0)} accepted, "
                f"{qg['continuous_po_reviews'].get('non_accepted_with_po_comment_count', 0)} deferred/rejected/in-flight) "
                f"— distinct from Weekly PO Decision Session minutes (`po_sessions.jsonl`)."
            ]
            if isinstance(qg.get("continuous_po_reviews"), dict)
            and (
                qg["continuous_po_reviews"].get("individually_reviewed_tickets_count", 0) > 0
                or (isinstance(qg.get("po_acceptance_split"), dict) and qg["po_acceptance_split"].get("total_accepted", 0) > 0)
            )
            else []
        ),
        "",
        "|| Gate / Stage || Sub-tasks || 1st-Time Pass || Revisions || FTPR % || Defect Escape Rate (p) ||",
    ]

    for g in range(1, 7):
        info = gates.get(f"gate_{g}")
        if not info and g == 6:
            continue
        info = info or {}
        ftpr_val = info.get("ftpr_percent")
        esc_val = info.get("escape_rate_p")
        esc_str = "N/A" if esc_val is None else str(esc_val)
        lines.append(
            f"| {info.get('name', f'Gate {g}')} | {info.get('total_subtasks', 0)} | "
            f"{info.get('passed_first_time', 0)} | {info.get('revisions', 0)} | "
            f"*{_fmt_pct(ftpr_val)}* | {esc_str} |"
        )

    def _fmt_p(val):
        return "N/A" if val is None else str(val)

    p6_str = f", p6={_fmt_p(sc.get('p6_final_review_agent_escape'))}" if "p6_final_review_agent_escape" in sc else ""
    active_layers = sc.get("active_layers")
    active_note = f"; active layers: {', '.join(active_layers)}" if active_layers else ""
    lines.extend([
        "",
        "h3. 2. Empirical Swiss Cheese Multiplicative Defect Reduction (Reason Model)",
        f"* *Empirical Escape Rates*: p1={_fmt_p(sc.get('p1_analysis_escape'))}, p2={_fmt_p(sc.get('p2_req_test_spec_escape'))}, p3={_fmt_p(sc.get('p3_impl_plan_escape'))}, p4={_fmt_p(sc.get('p4_implementation_escape'))}, p5={_fmt_p(sc.get('p5_test_verification_escape'))}{p6_str}",
        f"* *Empirical Cumulative Escape Product*: P(escaped defect) = {_fmt_p(sc.get('theoretical_cumulative_escape_prob'))} (empirical, no synthetic floor{active_note})",
    ])

    pt = metrics.get("problem_trends", {})
    if pt:
        awaiting_cnt = pt.get("fixed_awaiting_human", 0)
        age_info = pt.get("open_bug_age_days") or {}
        age_by_sev = age_info.get("by_severity") or {}
        lines.extend([
            "",
            "h3. 3. Problem Trends & Defect Severity (ASPICE SUP.9)",
            f"* *Total Bugs*: {pt.get('total_bugs', 0)} (Open: {pt.get('open_bugs', 0)}, Awaiting Human: {awaiting_cnt}, Closed: {pt.get('closed_bugs', 0)}) | *Resolution Rate*: *{pt.get('resolution_rate_percent', 100.0)}%*",
            f"* *Open Bug Age (days)*: avg={age_info.get('avg', 0.0)}d, max={age_info.get('max', 0.0)}d, >7d={age_info.get('gt_7d', 0)}",
            "",
            "|| Severity || Total || Open || Awaiting Human || Closed || Avg Age (d) || Max Age (d) || >7d ||",
        ])
        by_sev = pt.get("by_severity", {})
        open_by_sev = pt.get("open_by_severity", {})
        awaiting_by_sev = pt.get("awaiting_human_by_severity", {})
        closed_by_sev = pt.get("closed_by_severity", {})
        for sev in SEVERITY_LEVELS:
            tot = by_sev.get(sev, 0)
            op = open_by_sev.get(sev, 0)
            aw = awaiting_by_sev.get(sev, 0)
            cl = closed_by_sev.get(sev, 0)
            s_age = age_by_sev.get(sev) or {}
            lines.append(
                f"| {sev} | {tot} | {op} | {aw} | {cl} | "
                f"{s_age.get('avg', 0.0)} | {s_age.get('max', 0.0)} | {s_age.get('gt_7d', 0)} |"
            )

        trend_points = pt.get("bug_trend_history")
        if not trend_points and history is not None:
            trend_points = _build_bug_trend_history(metrics, history=history)
        if trend_points:
            max_open = max((p.get("open_bugs", 0) for p in trend_points), default=0)
            lines.extend([
                "",
                "h4. Bug Trend vs Previous Sprints",
                "|| Sprint || Total || Open || Resolved || Crit/Maj/Min/Cos || Avg Age (d) || Res % || Open Trend ||",
            ])
            for p in trend_points:
                resolved_p = p.get("closed_bugs", 0) + p.get("fixed_awaiting_human", 0)
                sev_vec = f"{p.get('critical', 0)}/{p.get('major', 0)}/{p.get('minor', 0)}/{p.get('cosmetic', 0)}"
                bar = _render_ascii_bar(p.get("open_bugs", 0), max_open)
                lines.append(
                    f"| {p.get('sprint_name')} | {p.get('total_bugs', 0)} | {p.get('open_bugs', 0)} | "
                    f"{resolved_p} | {sev_vec} | {p.get('avg_open_age_days', 0.0)} | "
                    f"{p.get('resolution_rate_percent', 100.0)}% | `{bar}` |"
                )

    if spc and spc.get("has_history"):
        spc_num = "4" if pt else "3"
        lines.extend([
            "",
            f"h3. {spc_num}. Statistical Process Control (SPC — PA 4.2, Sample Size: {spc.get('sample_size')} Sprints)",
        ])
        for k, v in spc.get("limits", {}).items():
            if v.get("status_note"):
                lines.append(
                    f"* *{k.upper()}*: {v['status_note']} (informational; mu={v['mu']}, sigma={v['sigma']}, Control Band [LCL: {v['lcl']}, UCL: {v['ucl']}])"
                )
            else:
                lines.append(f"* *{k.upper()}*: mu={v['mu']}, sigma={v['sigma']} -> Control Band [LCL: {v['lcl']}, UCL: {v['ucl']}]")

        if spc.get("warnings"):
            lines.append("")
            lines.append("*Special Cause Variations Detected*:")
            for w in spc.get("warnings"):
                lines.append(f"* {w}")
        else:
            lines.append("*Process Stability*: All metrics within +/- 2sigma control limits (In Statistical Control).")
    elif spc and spc.get("baseline_reset"):
        spc_num = "4" if pt else "3"
        lines.extend([
            "",
            f"h3. {spc_num}. Statistical Process Control (SPC — PA 4.2, Baseline Reset for process_version={spc.get('process_version')})",
            "* *Process Stability*: New process baseline initialized; awaiting historical sprints in this process_version.",
        ])

    sa = metrics.get("static_analysis")
    if sa and format_static_analysis_lines is not None:
        sa_num = (4 if pt else 3) + (1 if (spc and (spc.get("has_history") or spc.get("baseline_reset"))) else 0)
        lines.extend(format_static_analysis_lines(sa, sa_num))

    plausibility_warnings = metrics.get("plausibility_warnings", [])
    if plausibility_warnings:
        lines.append("")
        for w in plausibility_warnings:
            lines.append(f"*⚠️ {w}*")

    advisory_signals = metrics.get("advisory_health_signals") or evaluate_advisory_efficiency_signals(metrics)
    adv_warnings = advisory_signals.get("warnings") or []
    if adv_warnings:
        lines.append("")
        lines.append("h3. Advisory Efficiency Health Signals (Non-Blocking — ATT-10666)")
        for w in adv_warnings:
            lines.append(f"* ⚠️ *{w}*")

    open_po_devs = metrics.get("open_po_deviations") or []
    po_oversight_status = metrics.get("po_oversight_status")
    po_absence = metrics.get("po_absence")
    if po_oversight_status == "PLANNED_ABSENCE" and isinstance(po_absence, dict):
        lines.extend([
            "",
            "h3. PO Oversight Mode (ATT-10665)",
            f"* *PO Oversight*: `PLANNED_ABSENCE` (`PO_AWAY` `{po_absence.get('start_date', '?')}..{po_absence.get('end_date', '?')}`"
            f"{': ' + po_absence['note'] if po_absence.get('note') else ''} — zero synthetic approval, zero deviation; finished tickets queued in `453`).",
        ])
    elif po_oversight_status == "ASYNC_ACTIVE":
        acc_cnt = int(((metrics.get("quality_gates") or {}).get("continuous_po_reviews") or {}).get("accepted_with_po_comment_count") or 0)
        lines.extend([
            "",
            "h3. PO Oversight Mode (ATT-10665)",
            f"* *PO Oversight*: `ASYNC_ACTIVE` — active `SUP.10` oversight via {acc_cnt} async Jira acceptance(s) with PO comment (zero `NOT_PERFORMED` deviation).",
        ])
    if open_po_devs:
        lines.append("")
        lines.append("h3. Open PO Review Deviations (ATT-9516)")
        for d in open_po_devs:
            lines.append(
                f"* ⚠️ *OPEN DEVIATION ({d.get('iso_week')})*: `{d.get('status')}` — {d.get('deviation')}"
            )

    schedule_tb = metrics.get("schedule_timebox")
    if isinstance(schedule_tb, dict):
        thresh = schedule_tb.get("threshold_minutes", MAN3_BP8_TIMEBOX_THRESHOLD_MINUTES)
        thresh_disp = int(thresh) if float(thresh).is_integer() else thresh
        overrun = schedule_tb.get("overrun_minutes", 0.0)
        if overrun == 0:
            overrun = 0.0
        if schedule_tb.get("is_overrun"):
            lines.extend([
                "",
                f"h3. MAN.3.BP8 Schedule Timebox Deviations (>{thresh_disp}m Overrun)",
                f"* ⚠️ *MAN.3.BP8 Schedule Timebox Deviation*: Schicht `{schedule_tb.get('sprint_name')}` "
                f"closed at `{schedule_tb.get('recorded_at_local')}` "
                f"(+{overrun}m past nominal `{schedule_tb.get('nominal_end_local')}`, threshold > {thresh_disp}m). "
                "Log root cause in `docs/engineering/retros/Sprint_Review_and_Retro_<KEY>.md` and weekly `Wochen Review & Retro`.",
            ])
        else:
            sign = "+" if overrun > 0 else ""
            lines.extend([
                "",
                "h3. MAN.3.BP8 Schedule Timebox Check",
                f"* *Schicht Timebox (MAN.3.BP8)*: Within timebox ({sign}{overrun}m vs nominal `{schedule_tb.get('nominal_end_local')}`, threshold <= {thresh_disp}m).",
            ])

    return "\n".join(lines)
