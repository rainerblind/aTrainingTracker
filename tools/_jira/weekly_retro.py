"""Modularized Jira subsystem `weekly_retro` behind `tools/jira_util.py`."""

import base64
import contextlib
import fcntl
import hashlib
import json
import math
import os
import random
import re
import ssl
import subprocess
import sys
import tempfile
import time
import urllib.request
from datetime import date, datetime, timedelta, timezone
from urllib.parse import urlencode
from _jira.diagnostics import _facade_file, _log_swallowed_exception, ju

_ISO_WEEK_TOKEN_RE = re.compile(r"(?<!\d)(20\d{2})-(?:KW|W)(\d{1,2})(?!\d)", re.IGNORECASE)
_WEEKLY_RETRO_SUMMARY_PREFIX_RE = re.compile(
    r"^\s*wochen\s+review\s*(?:&|and)\s*retro", re.IGNORECASE
)


def resolve_target_iso_week(sprint_name=None, target_week=None):
    """
    Derives canonical ISO week ('YYYY-KWww') from target_week or a Schicht/sprint name's
    embedded YYYY-MM-DD date (e.g. '2026-11-29_03_Nacht' -> '2026-KW48'), falling back to
    date.today().isocalendar() when no valid date/week is provided.
    """
    if target_week:
        m_week = _ISO_WEEK_TOKEN_RE.search(str(target_week))
        if m_week:
            return f"{int(m_week.group(1))}-KW{int(m_week.group(2)):02d}"

    if sprint_name:
        s_text = str(sprint_name)
        m_date = ju._SCHICHT_DATE_RE.search(s_text)
        if m_date:
            try:
                d = ju.date(int(m_date.group(1)), int(m_date.group(2)), int(m_date.group(3)))
                iso_year, iso_week, _ = d.isocalendar()
                return f"{iso_year}-KW{iso_week:02d}"
            except ValueError as _exc:
                _log_swallowed_exception("weekly_retro.resolve_target_iso_week:26", _exc)
        m_week = _ISO_WEEK_TOKEN_RE.search(s_text)
        if m_week:
            return f"{int(m_week.group(1))}-KW{int(m_week.group(2)):02d}"

    iso_year, iso_week, _ = ju.date.today().isocalendar()
    return f"{iso_year}-KW{iso_week:02d}"


def _summary_matches_iso_week(summary, target_week):
    """Returns True iff summary contains an explicit ISO week token matching target_week ('YYYY-KWww')."""
    m_target = _ISO_WEEK_TOKEN_RE.search(str(target_week or ""))
    if not m_target:
        return False
    target_year, target_wk = int(m_target.group(1)), int(m_target.group(2))
    for y_str, wk_str in _ISO_WEEK_TOKEN_RE.findall(str(summary or "")):
        if int(y_str) == target_year and int(wk_str) == target_wk:
            return True
    return False


def _find_open_weekly_retro_issue(target_week, role="coordinator", config=None, require_wochen_prefix=False):
    """
    Searches open 'Wochen Review' tickets under Epic ATT-232 and returns the first issue
    whose summary strictly matches `target_week` ('YYYY-KWww').
    """
    if config is None:
        config = ju.get_config(role=role)
    jql = 'project = ATT AND parent = ATT-232 AND status != "Erledigt" AND summary ~ "Wochen Review" ORDER BY created DESC'
    existing = ju.paged_jql_search(jql, ["summary", "status", "labels"], role=role, config=config)
    for issue in existing or []:
        summary = (issue.get("fields") or {}).get("summary", "")
        if not _summary_matches_iso_week(summary, target_week):
            continue
        if require_wochen_prefix:
            if not _WEEKLY_RETRO_SUMMARY_PREFIX_RE.search(summary):
                continue
        elif not (ju.is_weekly_retro_ticket(issue) or _WEEKLY_RETRO_SUMMARY_PREFIX_RE.search(summary)):
            continue
        return issue
    return None


def _build_weekly_po_session_runbook(week_label):
    """Returns the unified Weekly PO Decision Session preparation & recording runbook for `week_label`."""
    digest_target = f"docs/engineering/reviews/po_digest_{week_label}.md"
    return (
        f"h3. Weekly PO Decision Session & Signed Baseline Runbook ({week_label})\n"
        "*Cadence & Governance*: Conducted on *Monday* after Sunday `03_Nacht` closes (`ATT-9545`, `ATT-9516`, "
        "`ATT-10163`, `Rule 3.1.3`, `Rule 3.5`), when this completed rolling ticket routes into "
        "`Bereit für PO Abnahme` (ID `453`) assigned to `human`.\n"
        f"1. *Generate Weekly PO Digest*: Run `python3 tools/po_weekly_session.py generate-digest --week {week_label}` "
        f"to produce `{digest_target}` (new/changed `REQ-*`/`SYSREQ-*`, governed `DOC-*` working-tip deltas, "
        "release scope diff, 2 random audit samples, open deviations, and weekly method scorecard).\n"
        "2. *Conduct Unified Monday Review, Retro & PO Decision Session (30–60 min)*: Review the week's `Schicht` "
        "rollups, SPC trends, Risk Register, and digest with the human PO, resolve scope/risk/release decisions, "
        "and select the candidate `develop` baseline SHA.\n"
        "3. *Record Authentic Decision*: Persist the signed `Human-Approved` baseline record in "
        "`docs/engineering/reviews/po_sessions.jsonl` (with optional `--tag` / `--post-jira` / `--stamp-all`):\n"
        f"   `python3 tools/po_weekly_session.py record-session --week {week_label} --baseline-sha <SHA> --minutes <N> --tag --post-jira --stamp-all --notes \"<Decisions>\"`\n"
        "4. *Truthfulness Rule (No Synthetic Approvals)*: If the week closes without a PO session, record an explicit "
        "truthful deviation instead:\n"
        f"   `python3 tools/po_weekly_session.py record-session --week {week_label} --not-performed --notes \"<Reason>\"`\n"
    )


def ensure_weekly_retro_ticket(role="coordinator", sprint_name=None, target_week=None):
    """
    Dual-Ticket Retrospective Model (ATT-8030, ATT-9899, ATT-10163):
    Ensures one open rolling 'Wochen Review & Retro - YYYY-KWww' ticket exists under
    Epic ATT-232 matching the target ISO week derived from sprint_name/target_week
    (falling back to date.today().isocalendar()), auto-creating it in Product Backlog
    (without human-execution) with the unified Weekly PO Decision Session runbook embedded.
    """
    config = ju.get_config(role=role)
    week_label = resolve_target_iso_week(sprint_name=sprint_name, target_week=target_week)
    existing_issue = _find_open_weekly_retro_issue(
        week_label, role=role, config=config, require_wochen_prefix=True
    )
    if existing_issue:
        summary = (existing_issue.get("fields") or {}).get("summary", "")
        status = (existing_issue.get("fields") or {}).get("status", {}).get("name", "Unknown")
        print(f"Rolling Wochen Review & Retro ticket already open: {existing_issue['key']} — {summary} [{status}]")
        return existing_issue["key"]

    summary = f"Wochen Review & Retro - {week_label}"
    desc = (
        f"h2. Rolling Weekly Review, Retro & PO Decision Session ({week_label})\n"
        "*Cadence*: Collects all 21 autonomous `Schicht` rollups from Monday `01_Früh` through Sunday `03_Nacht` "
        "(closing Monday `05:00`) in Product Backlog, then routes into `Bereit für PO Abnahme` (ID `453`) on Monday "
        "for the unified PO review, retro & baseline sign-off (`ATT-8030`, `ATT-10163`).\n"
        "*Scope*: Weekly SPC control trends (PA 4.2), Risk Register updates, ASPICE skill hardening, "
        "cross-vendor review synthesis, and Weekly PO Decision Session baseline sign-off.\n\n"
        + _build_weekly_po_session_runbook(week_label)
    )
    new_key = ju.create_issue(
        summary=summary,
        description=desc,
        issuetype_id="Verbesserung",
        parent_key="ATT-232",
        role=role,
        add_to_sprint=False,
        labels=["ceremony", "process", "retro", "weekly-retro"],
        rank_top=False,
        points=1.0,
    )
    print(f"Created rolling Wochen Review & Retro ticket {new_key} ({week_label}).")
    return new_key


def resolve_weekly_retro_ticket_for_post(target_week, role="coordinator"):
    """
    Resolves the rolling 'Wochen Review & Retro - <YYYY>-KW<ww>' ticket for `target_week`
    when posting a signed Weekly PO Decision Session record (--post-jira): prefers an open
    ticket, falls back to an already-closed matching ticket (avoiding duplicate creation),
    and calls ensure_weekly_retro_ticket(..., target_week=...) only if none exists.
    """
    week_label = resolve_target_iso_week(target_week=target_week)
    config = ju.get_config(role=role)
    open_issue = _find_open_weekly_retro_issue(
        week_label, role=role, config=config, require_wochen_prefix=True
    )
    if open_issue:
        return open_issue["key"]
    jql = 'project = ATT AND parent = ATT-232 AND summary ~ "Wochen Review" ORDER BY created DESC'
    any_issues = ju.paged_jql_search(jql, ["summary", "status", "labels"], role=role, config=config)
    for issue in any_issues or []:
        summary = (issue.get("fields") or {}).get("summary", "")
        if _WEEKLY_RETRO_SUMMARY_PREFIX_RE.search(summary) and _summary_matches_iso_week(summary, week_label):
            return issue["key"]
    return ju.ensure_weekly_retro_ticket(role=role, target_week=week_label)


def _fetch_all_issue_comments(issue_key, role="coordinator", config=None, api_ver=2):
    """Paginates Jira issue comments (REST v2 or v3) across >100-comment tickets."""
    if config is None:
        config = ju.get_config(role=role)
    base = config["JIRA_URL"].rstrip("/")
    all_c, start_at = [], 0
    while True:
        res = ju.jira_request(f"{base}/rest/api/{api_ver}/issue/{issue_key}/comment?startAt={start_at}&maxResults=100", role=role)
        batch = (res or {}).get("comments") or []
        all_c.extend(batch)
        total = int((res or {}).get("total", len(all_c)) or 0)
        start_at += len(batch)
        if not batch or start_at >= total:
            break
    return all_c


def find_weekly_rollup_comment(weekly_key, marker, role="coordinator"):
    """Returns latest comment matching `marker`, preferring comments authored by `role`, or None."""
    try:
        role_acc = ju.ROLE_ACCOUNT_IDS.get((role or "").strip().lower())
        latest_any = latest_own = None
        for c in _fetch_all_issue_comments(weekly_key, role=role, api_ver=2):
            text = ju.extract_text_from_comment_body(c.get("body", ""))
            if marker in text:
                acc_id = (c.get("author") or {}).get("accountId")
                rec = {"id": c.get("id"), "body": c.get("body"), "text": text, "author_account_id": acc_id}
                latest_any = rec
                if role_acc and acc_id == role_acc:
                    latest_own = rec
        return latest_own if latest_own is not None else latest_any
    except Exception:
        return None


MIN_RETRO_ROLLUP_BODY_CHARS = 300
_RETRO_PLACEHOLDER_RE = re.compile(r"^(?:[-*_.]+|tbd|todo|n/?a|none|pending|\.\.\.)$", re.IGNORECASE)
_NON_COORDINATOR_DISP_RE = re.compile(r"\b(?:agent\s*[12]|implementer|reviewer|auditor|qa)\b", re.IGNORECASE)


def _has_substantive_section_body(body_lines):
    """Returns True if section body has non-placeholder text (>= 10 alphanumeric chars, excluding headings)."""
    kept = []
    for raw in (body_lines or ()):
        s = str(raw or "").strip()
        if not s or _RETRO_PLACEHOLDER_RE.match(s) or re.match(r"^(?:#{1,6}|h[1-6]\.)\s+", s):
            continue
        kept.append(s)
    return len(re.sub(r"[^A-Za-z0-9]", "", "\n".join(kept))) >= 10


def _is_coordinator_comment(comment, config=None):
    """Verifies Jira comment authorship against Coordinator accountId/displayName (rejects missing/spoofed authors)."""
    author = (comment or {}).get("author") or {}
    acc_id = str(author.get("accountId") or "").strip()
    disp = str(author.get("displayName") or author.get("name") or "").strip()
    coord_id = str(((config or {}).get("JIRA_COORDINATOR_ACCOUNT_ID") or ju.ROLE_ACCOUNT_IDS.get("coordinator") or "")).strip()
    if acc_id:
        if coord_id:
            return acc_id == coord_id
        non_coord_ids = {str(v).strip() for k, v in ju.ROLE_ACCOUNT_IDS.items() if k != "coordinator" and str(v or "").strip()}
        if acc_id in non_coord_ids:
            return False
    if disp:
        if _NON_COORDINATOR_DISP_RE.search(disp):
            return False
        return "coordinator" in disp.lower()
    return False


def _adf_body_to_lines(body):
    """Converts Jira Cloud v3 ADF dict (preserving heading levels, inlineCard URLs, and block newlines) or raw text to lines."""
    if not isinstance(body, dict):
        return str(body or "")
    block_types = {"paragraph", "listItem", "codeBlock", "blockquote"}
    lines = []
    def _inline(n):
        if isinstance(n, list):
            return "".join(_inline(c) for c in n)
        if not isinstance(n, dict):
            return ""
        nt, attrs = n.get("type"), n.get("attrs") or {}
        if nt == "hardBreak": return "\n"
        if nt == "text": return str(n.get("text") or "")
        if nt in ("inlineCard", "blockCard", "embedCard"): return str(attrs.get("url") or attrs.get("text") or "")
        if nt in ("mention", "emoji"): return str(attrs.get("text") or attrs.get("shortName") or "")
        return _inline(n.get("content") or ())
    def _walk(n):
        if isinstance(n, list):
            for c in n: _walk(c)
            return
        if not isinstance(n, dict):
            return
        nt = n.get("type")
        if nt == "heading":
            t = _inline(n.get("content") or ()).strip()
            if t: lines.append(f"h{(n.get('attrs') or {}).get('level', 4)}. {t}")
        elif nt == "tableRow":
            cells = [_inline(c).strip() for c in (n.get("content") or ()) if isinstance(c, dict)]
            if any(cells): lines.append(" | ".join(cells))
        elif nt in block_types:
            kids = n.get("content") or ()
            if nt == "listItem" and any(isinstance(k, dict) and k.get("type") in (block_types | {"bulletList", "orderedList", "heading"}) for k in kids):
                _walk(kids)
            else:
                t = _inline(kids).strip()
                if t: lines.append(t)
        else:
            _walk(n.get("content") or ())
    _walk(body)
    return "\n".join(lines)


def _validate_retro_rollup_comment(comment, sprint_name=None, retro_key=None, retro_filename=None, config=None):
    """Validates matching [Schicht-Retro-Rollup] comment for Coordinator authorship, >= 300 chars, and non-empty Proposals/QA Findings/Risk Review."""
    txt = _adf_body_to_lines((comment or {}).get("body", ""))
    if "[Schicht-Retro-Rollup:" not in txt:
        return False, None
    if not (bool(sprint_name and f"[Schicht-Retro-Rollup: {sprint_name}]" in txt) or bool((retro_key and retro_key in txt) or (retro_filename and retro_filename in txt))):
        return False, None
    if not _is_coordinator_comment(comment, config=config):
        author = (comment or {}).get("author") or {}
        return False, f"non-coordinator author '{author.get('displayName') or author.get('accountId') or 'unknown'}'"
    body_clean = re.sub(r"^\s*\[Automated comment by [^\]]+\]\s*", "", txt).strip()
    if len(body_clean) < MIN_RETRO_ROLLUP_BODY_CHARS:
        return False, f"body too short ({len(body_clean)} < {MIN_RETRO_ROLLUP_BODY_CHARS} chars)"
    sections, cur_sec = {"proposals": [], "qa_findings": [], "risk_review": []}, None
    for raw_ln in body_clean.splitlines():
        s = raw_ln.strip()
        m_h = re.match(r"^(?:h[1-6]\.\s*|#{1,6}\s*|\*\s+\*|\*\*)([^\n]+)$", s)
        if m_h:
            low = m_h.group(1).lower()
            if re.search(r"\bproposals?\b", low):
                cur_sec = "proposals"; continue
            if re.search(r"\bqa\s+findings\b", low):
                cur_sec = "qa_findings"; continue
            if re.search(r"\brisk\s+(?:register\s+)?review\b", low):
                cur_sec = "risk_review"; continue
            if s.startswith(("h1.", "h2.", "h3.", "h4.", "## ")):
                cur_sec = None; continue
        if cur_sec is not None:
            sections[cur_sec].append(raw_ln)
    missing = [k for k in ("proposals", "qa_findings", "risk_review") if not _has_substantive_section_body(sections[k])]
    return (False, f"missing/empty required sections ({', '.join(missing)})") if missing else (True, "ok")


def _weekly_rollup_already_posted(weekly_key, marker, role="coordinator", require_valid_retro_rollup=False, sprint_name=None):
    """Checks whether a rollup comment containing `marker` (optionally validated) is already present."""
    try:
        config = ju.get_config(role=role)
        for c in _fetch_all_issue_comments(weekly_key, role=role, config=config, api_ver=3):
            if marker not in ju.extract_text_from_comment_body(c.get("body", "")):
                continue
            if not require_valid_retro_rollup or _validate_retro_rollup_comment(c, sprint_name=sprint_name, config=config)[0]:
                return True
    except Exception as _exc:
        _log_swallowed_exception("weekly_retro._weekly_rollup_already_posted:315", _exc)
    return False


def format_weekly_metrics_rollup(metrics, spc=None, retro_key=None):
    """Formats a compact Schicht scorecard rollup comment for the rolling Wochen Review & Retro ticket."""
    s_name = metrics.get("sprint_name", "Unknown")
    tp = metrics.get("throughput", {})
    qg = metrics.get("quality_gates", {})
    gates = qg.get("gates", {})
    gate6 = gates.get("gate_6") or {}
    marker = f"[Schicht-Scorecard-Rollup: {s_name}]"

    retro_ref = f" ({retro_key})" if retro_key else ""
    overall_note = ((spc or {}).get("limits", {}).get("overall_ftpr", {}) or {}).get("status_note")
    overall_note_str = f" [{overall_note}]" if overall_note else ""
    overall_scope = qg.get("overall_ftpr_scope")
    if overall_scope == "active_gates_e2e" and qg.get("total_e2e_evaluated") is not None:
        overall_label = "Active-Gates E2E FTPR"
        overall_count = qg.get("total_e2e_evaluated", 0)
        overall_unit = "active gate checks"
        g3_ftpr = qg.get("gate_3_ftpr_percent")
        if g3_ftpr is None and isinstance(gates.get("gate_3"), dict):
            g3_ftpr = gates["gate_3"].get("ftpr_percent")
        g3_total = (gates.get("gate_3") or {}).get("total_subtasks", qg.get("total_subtasks_evaluated", 0))
        g3_str = (
            f" | *Gate 3 FTPR (Tier-A Impl-Plan)*: *{g3_ftpr}%* ({g3_total} sub-tasks)"
            if g3_ftpr is not None else ""
        )
        e2e_str = ""
    else:
        overall_label = "Gate 1–5 FTPR"
        overall_count = qg.get("total_subtasks_evaluated", 0)
        overall_unit = "sub-tasks"
        g3_str = ""
        e2e_str = (
            f" | *End-to-End (1–6)*: *{qg.get('end_to_end_ftpr_percent')}%*"
            if "end_to_end_ftpr_percent" in qg else ""
        )
    lines = [
        f"h3. {marker}{retro_ref}",
        f"* *Throughput*: {tp.get('completed_tickets', 0)}/{tp.get('total_tickets', 0)} tickets ({tp.get('completion_rate_percent', 0)}%) | *Velocity*: {tp.get('completed_story_points', 0)} SP",
        f"* *{overall_label}*: *{qg.get('overall_ftpr_percent', 0)}%* ({overall_count} {overall_unit}){overall_note_str}"
        + g3_str
        + e2e_str
        + (f" | *Stage 6 FTPR*: *{gate6.get('ftpr_percent')}%*" if gate6 else ""),
    ]
    spc_warnings = (spc or {}).get("warnings") or []
    if spc_warnings:
        lines.append("* *PA 4.2 SPC Special Cause Alerts*:")
        for w in spc_warnings:
            lines.append(f"** {w}")
    elif (spc or {}).get("has_history"):
        lines.append("* *PA 4.2 SPC Status*: In Statistical Control")
    try:
        from sprint_metrics import evaluate_advisory_efficiency_signals
        advisory = evaluate_advisory_efficiency_signals(metrics)
        for adv_w in (advisory.get("warnings") or []):
            lines.append(f"* ⚠️ {adv_w}")
    except Exception as _exc:
        _log_swallowed_exception("weekly_retro.format_weekly_metrics_rollup:375", _exc)
    return "\n".join(lines)


def post_metrics_rollup_to_weekly_retro(metrics, spc=None, retro_key=None, role="coordinator"):
    """
    Idempotently posts a compact Schicht scorecard rollup onto the active rolling
    'Wochen Review & Retro' ticket so metrics & SPC alerts persist even after per-Schicht
    Review & Retro tickets are closed (Interactive-PO / ATT-8223).
    """
    s_name = metrics.get("sprint_name", "Unknown")
    marker = f"[Schicht-Scorecard-Rollup: {s_name}]"
    weekly_key = ju.ensure_weekly_retro_ticket(role=role, sprint_name=s_name)
    if not weekly_key or weekly_key == retro_key:
        return None
    if ju._weekly_rollup_already_posted(weekly_key, marker, role=role):
        print(f"Weekly scorecard rollup for '{s_name}' already posted to {weekly_key}; skipping duplicate.")
        return weekly_key
    body = format_weekly_metrics_rollup(metrics, spc=spc, retro_key=retro_key)
    ju.add_comment(weekly_key, body, role=role)
    print(f"Posted weekly scorecard rollup for '{s_name}' to {weekly_key}.")
    return weekly_key


def extract_retro_highlights_markdown(retro_file_path, require_complete=False):
    """
    Extracts full non-empty Delivery Summary (ATT-10507), Proposals, QA Findings, and Risk Review
    sections from docs/engineering/retros/Sprint_Review_and_Retro_<KEY>.md.
    When require_complete=True, raises ValueError if any of the 4 required sections is missing/empty.
    """
    if not retro_file_path or not os.path.isfile(retro_file_path):
        if require_complete:
            raise ValueError(f"Retro file not found: {retro_file_path}")
        print(f"WARNING: Retro file not found for Delivery Summary extraction: {retro_file_path}", file=sys.stderr)
        return ""
    with open(retro_file_path, "r", encoding="utf-8") as f:
        lines = f.read().splitlines()

    title = ""
    sections = {}
    cur_key = None
    cur_heading = None
    cur_body = []

    def _flush():
        nonlocal cur_key, cur_heading, cur_body
        if cur_key and cur_heading and _has_substantive_section_body(cur_body):
            sections[cur_key] = (cur_heading, list(cur_body))
        cur_key = None
        cur_heading = None
        cur_body = []

    for line in lines:
        stripped = line.strip()
        if not title and stripped.startswith("# "):
            title = stripped[2:].strip()
            continue
        if stripped.startswith("## "):
            _flush()
            heading = stripped[3:].strip()
            low = heading.lower()
            if (
                "delivery_summary" not in sections
                and "risk" not in low
                and any(
                    tok in low
                    for tok in (
                        "sprint review", "delivered", "delivery", "planned vs. completed",
                        "story point velocity", "story-point velocity", "velocity summary",
                        "scope summary", "shipped scope", "executive summary", "sprint summary",
                        "sprint velocity",
                    )
                )
            ):
                cur_key, cur_heading = "delivery_summary", heading
            elif "proposals" not in sections and any(
                tok in low for tok in ("proposal", "retrospective", "insight", "improvement", "what went well")
            ):
                cur_key, cur_heading = "proposals", heading
            elif "qa_findings" not in sections and any(
                tok in low for tok in ("qa findings", "qa audit", "corrective action", "spot-check")
            ):
                cur_key, cur_heading = "qa_findings", heading
            elif "risk_review" not in sections and any(
                tok in low for tok in ("risk review", "risk register", "per-sprint risk", "per-schicht risk")
            ):
                cur_key, cur_heading = "risk_review", heading
            continue
        if stripped.startswith("### ") and "risk_review" not in sections and cur_key != "risk_review":
            sub_h = stripped[4:].strip()
            if any(tok in sub_h.lower() for tok in ("risk review", "risk register")):
                _flush()
                cur_key, cur_heading = "risk_review", sub_h
                continue
        if cur_key is not None:
            if stripped != "---":
                cur_body.append(line)
    _flush()

    required_specs = (
        ("delivery_summary", "Delivery Summary", ("delivery",)),
        ("proposals", "Proposals & Retrospective Insights", ("proposal",)),
        ("qa_findings", "QA Findings & Corrective Actions", ("qa findings",)),
        ("risk_review", "Risk Review", ("risk review", "risk register")),
    )
    missing = [label for key, label, _ in required_specs if key not in sections]
    if require_complete and missing:
        raise ValueError(f"Retro file '{retro_file_path}' missing or empty required section(s): {', '.join(missing)}")
    if "delivery_summary" not in sections:
        print(f"WARNING: Delivery Summary section missing or empty in '{retro_file_path}'.", file=sys.stderr)

    out = []
    if title:
        disp_path = os.path.relpath(retro_file_path) if os.path.isabs(retro_file_path) else retro_file_path
        out.append(f"* *Source Retro*: {title} (`{disp_path}`)")
    for key, label, match_tokens in required_specs:
        if key not in sections:
            continue
        heading, body_lines = sections[key]
        low_h = heading.lower()
        rendered_h = heading if any(tok in low_h for tok in match_tokens) else f"{label} — {heading}"
        out.extend(["", f"h4. {rendered_h}", *body_lines])
    return "\n".join(out).strip()


def ensure_prior_week_method_scorecard_recorded(repo_root=None, role="coordinator", today=None):
    """
    ATT-9897: Backfills ONLY the completed prior ISO week into docs/engineering/metrics/method_scorecard.jsonl
    (and posts/updates its Wochen Review & Retro comment) if missing. Never writes the active in-progress
    week at Ceremony 1 / Schicht startup so 0-ticket snapshots are never persisted or frozen.
    Returns True if a missing prior-week record was synced, False if already present.
    """
    from datetime import timedelta as _td

    effective_root = repo_root if repo_root is not None else os.path.abspath(os.path.join(ju._tools_dir, ".."))
    ref_today = today or ju.date.today()
    prev_week = resolve_target_iso_week(target_week=(ref_today - _td(days=7)).strftime("%G-KW%V"))
    scorecard_path = os.path.join(effective_root, "docs", "engineering", "metrics", "method_scorecard.jsonl")
    has_prev = False
    if os.path.isfile(scorecard_path):
        with open(scorecard_path, "r", encoding="utf-8") as _sf:
            for ln in _sf:
                ln_s = ln.strip()
                if not ln_s:
                    continue
                try:
                    if json.loads(ln_s).get("iso_week") == prev_week:
                        has_prev = True
                        break
                except json.JSONDecodeError:
                    continue
    if has_prev:
        return False
    ju.sync_weekly_method_scorecard(
        target_week=prev_week,
        repo_root=effective_root,
        role=role,
        post_to_weekly_retro=True,
    )
    return True


def sync_weekly_method_scorecard(
    sprint_name=None,
    target_week=None,
    repo_root=None,
    role="coordinator",
    post_to_weekly_retro=True,
):
    """
    ATT-9897: Computes and idempotently persists the weekly Method Scorecard to
    docs/engineering/metrics/method_scorecard.jsonl, and optionally posts it
    idempotently to the target week's rolling 'Wochen Review & Retro' ticket.
    """
    effective_root = repo_root if repo_root is not None else os.path.abspath(os.path.join(ju._tools_dir, ".."))
    import method_scorecard

    week_label = resolve_target_iso_week(sprint_name=sprint_name, target_week=target_week)
    head_state = ju._check_git_repo_head_state(effective_root)
    git_ref = "HEAD" if head_state.get("is_git_repo") else "develop"

    pm_path = os.path.join(effective_root, "docs", "engineering", "metrics", "process_metrics.jsonl")
    baseline_path = os.path.join(effective_root, "docs", "engineering", "metrics", "baseline_2026-KW47.json")
    po_sessions_path = os.path.join(effective_root, "docs", "engineering", "reviews", "po_sessions.jsonl")
    scorecard_jsonl = os.path.join(effective_root, "docs", "engineering", "metrics", "method_scorecard.jsonl")

    card = method_scorecard.compute_scorecard(
        iso_week=week_label,
        repo_root=effective_root,
        ref=git_ref,
        baseline_path=baseline_path,
        process_metrics_path=pm_path,
        po_sessions_path=po_sessions_path,
        query_jira=True,
        role=role,
    )
    method_scorecard.persist_scorecard_jsonl(card, jsonl_path=scorecard_jsonl)
    if post_to_weekly_retro:
        method_scorecard.post_scorecard_to_weekly_retro(card, role=role)
        try:
            method_scorecard.sync_v5_release_burnup_to_weekly_retro(
                iso_week=week_label,
                repo_root=effective_root,
                role=role,
                upload_png=True,
            )
        except Exception as exc:
            print(f"Warning: Failed to sync weekly V5.0.0 release burn-up: {exc}", file=sys.stderr)
    return card, scorecard_jsonl


def post_weekly_retro_rollup(
    sprint_arg=None,
    retro_file=None,
    note=None,
    role="coordinator",
    sync_scorecard=False,
    repo_root=None,
    weekly_key=None,
):
    """
    Requires --as coordinator; extracts full Delivery Summary, Proposals, QA Findings, and Risk Review
    sections from Sprint_Review_and_Retro_<KEY>.md and idempotently posts them onto Wochen Review & Retro.
    """
    if role != "coordinator":
        print(
            f"ERROR: Role '{role}' is not authorized to run 'post-weekly-rollup'. Restricted strictly to '--as coordinator' (Q51-04).",
            file=sys.stderr,
        )
        sys.exit(1)

    config = ju.get_config(role=role)
    base = config["JIRA_URL"].rstrip("/")
    boards = ju.jira_request(f"{base}/rest/agile/1.0/board", role=role).get("values", [])
    if not boards:
        print("Error: No Agile board found.", file=sys.stderr)
        return None
    board_id = boards[0]["id"]
    target_sprint = ju.resolve_sprint_object(base, board_id, sprint_arg=sprint_arg, role=role)
    if not target_sprint:
        print(f"Error: Sprint '{sprint_arg or 'active sprint'}' not found.", file=sys.stderr)
        return None

    s_id = target_sprint["id"]
    s_name = target_sprint["name"].strip()

    retro_key = None
    if not retro_file:
        sprint_issues = ju.fetch_all_sprint_issues(base, s_id, "summary,issuetype,labels", role=role)
        for i in sprint_issues:
            if ju.is_per_schicht_retro_ceremony_ticket(i, allow_fallback=False):
                retro_key = i["key"]
                break
        if retro_key:
            effective_root = repo_root if repo_root is not None else os.path.abspath(os.path.join(ju._tools_dir, ".."))
            candidate = os.path.join(effective_root, "docs", "engineering", "retros", f"Sprint_Review_and_Retro_{retro_key}.md")
            if os.path.isfile(candidate):
                retro_file = candidate
    else:
        m_rk = re.search(r"Sprint_Review_and_Retro_(ATT-\d+)\.md$", os.path.basename(retro_file))
        if m_rk:
            retro_key = m_rk.group(1)

    try:
        extracted = extract_retro_highlights_markdown(retro_file, require_complete=True)
    except ValueError as exc:
        print(f"ERROR: post-weekly-rollup rejected incomplete retro deliverable: {exc}", file=sys.stderr)
        sys.exit(1)

    marker = f"[Schicht-Retro-Rollup: {s_name}]"
    resolved_weekly_key = weekly_key or ju.ensure_weekly_retro_ticket(role=role, sprint_name=s_name)
    if not resolved_weekly_key:
        print("Warning: Could not resolve rolling Wochen Review & Retro ticket.", file=sys.stderr)
        return None
    if ju._weekly_rollup_already_posted(
        resolved_weekly_key, marker, role=role, require_valid_retro_rollup=True, sprint_name=s_name
    ):
        print(f"Weekly retro findings rollup for '{s_name}' already posted by Coordinator to {resolved_weekly_key}; skipping duplicate.")
    else:
        parts = [f"h3. {marker}" + (f" ({retro_key})" if retro_key else ""), extracted]
        if note:
            parts.append(f"\n* *Additional PO/Coordinator Note*: {note}")
        ju.add_comment(resolved_weekly_key, "\n".join(parts), role=role)
        print(f"Posted weekly retro findings rollup for '{s_name}' to {resolved_weekly_key}.")

    if sync_scorecard:
        try:
            ju.sync_weekly_method_scorecard(
                sprint_name=s_name,
                repo_root=repo_root,
                role=role,
                post_to_weekly_retro=True,
            )
        except Exception as exc:
            print(f"Warning: Failed to sync weekly method scorecard: {exc}", file=sys.stderr)
    return resolved_weekly_key


def format_schicht_handoff_comment(
    schicht_name, develop_sha="", tier2_mode="merge-safety", tier2_status="PASS",
    delivered=None, delivered_sp=None, wip=None, apk_status="N/A",
    archived_453=0, blockers=None, max_lines=15, po_absence=None,
):
    """ATT-10664 / REQ-PRO-177.1 & ATT-10665 / REQ-PRO-190.2: Concise <= 15-line per-Schicht handoff for rolling Wochen Review & Retro."""
    s_name = str(schicht_name or "").strip()
    deliv_items = [str(x).strip() for x in (delivered or []) if str(x).strip()]
    deliv_str = (", ".join(deliv_items[:6]) + f" (+{len(deliv_items) - 6} more)") if len(deliv_items) > 6 else (", ".join(deliv_items) or "None")
    sp_suffix = f" ({delivered_sp} SP)" if delivered_sp is not None and str(delivered_sp).strip() != "" else ""
    wip_items = [str(x).strip() for x in (wip or []) if str(x).strip()]
    wip_str = ("; ".join(wip_items[:4]) + f" (+{len(wip_items) - 4} more)") if len(wip_items) > 4 else ("; ".join(wip_items) or "None")
    blk_items = [str(x).strip() for x in (blockers or []) if str(x).strip()]
    blk_str = ("; ".join(blk_items[:3]) + f" (+{len(blk_items) - 3} more)") if len(blk_items) > 3 else ("; ".join(blk_items) or "None")
    lines = [
        f"h4. [Schicht-Handoff: {s_name}]",
        f"* *develop SHA*: `{str(develop_sha or 'UNKNOWN').strip()[:12]}` | *Tier-2*: `{str(tier2_mode or 'merge-safety').strip()}` ({str(tier2_status or 'PASS').strip()})",
        f"* *Delivered*: {len(deliv_items)} ticket(s){sp_suffix} — {deliv_str}",
        f"* *Carryover WIP*: {wip_str}",
        f"* *APK / 453*: {str(apk_status or 'N/A').strip()} | Archived to `453`: {int(archived_453 or 0)}",
        f"* *Blockers / Notes*: {blk_str}",
    ]
    if isinstance(po_absence, dict) and po_absence.get("start_date") and po_absence.get("end_date"):
        note_s = f" ({po_absence['note']})" if po_absence.get("note") else ""
        lines.append(
            f"* *PO Mode*: `PLANNED_ABSENCE` (`PO_AWAY` `{po_absence['start_date']}..{po_absence['end_date']}`{note_s} — queued in `453`, zero synthetic approval)"
        )
    cap = max(1, min(int(max_lines or 15), 15))
    return "\n".join([ln for ln in lines if ln.strip()][:cap])


def post_schicht_handoff(
    schicht_name, develop_sha="", tier2_mode="merge-safety", tier2_status="PASS",
    delivered=None, delivered_sp=None, wip=None, apk_status="N/A",
    archived_453=0, blockers=None, target_week=None, role="coordinator",
    po_sessions_path=None, sprint_id=None, metrics_cache_path=None,
    recorded_at=None, write_default_cache=False,
):
    """ATT-10664 / REQ-PRO-177.1, ATT-10665 & ATT-11007 / REQ-PRO-197.1: Posts <= 15-line handoff & caches lightweight telemetry."""
    s_name = str(schicht_name or "").strip()
    if not s_name:
        raise ValueError("Error: --schicht is required for post-schicht-handoff.")
    marker = f"[Schicht-Handoff: {s_name}]"
    weekly_key = ju.ensure_weekly_retro_ticket(role=role, sprint_name=s_name, target_week=target_week)
    if not weekly_key:
        raise RuntimeError(f"Error: Could not resolve rolling Wochen Review & Retro ticket for '{s_name}'.")
    already_posted = ju.find_weekly_rollup_comment(weekly_key, marker, role=role) is not None

    metrics_record = None
    persisted_cache_path = None
    try:
        import sprint_metrics as _sm
        resolved_cache, is_explicit_cache = _sm.resolve_schicht_metrics_cache_path(metrics_cache_path)
        should_persist = is_explicit_cache or write_default_cache
        existing_cached = None
        if already_posted and should_persist:
            for rec in _sm.load_schicht_metrics_cache(cache_path=resolved_cache):
                if str(rec.get("sprint_name") or "").strip().lower() == s_name.lower():
                    existing_cached = rec
                    break
        if already_posted and existing_cached is not None:
            # Preserve authentic original close timestamp on idempotent duplicate retries (ATT-11007 Stage 6)
            metrics_record = existing_cached
            persisted_cache_path = resolved_cache
        else:
            metrics_record = _sm.build_lightweight_schicht_metrics_record(
                schicht_name=s_name, delivered=delivered, delivered_sp=delivered_sp, wip=wip,
                develop_sha=develop_sha, tier2_mode=tier2_mode, tier2_status=tier2_status,
                archived_453=archived_453, sprint_id=sprint_id, recorded_at=recorded_at,
            )
            if should_persist:
                persisted_cache_path, _ = _sm.record_lightweight_schicht_metrics(metrics_record, cache_path=resolved_cache)
    except Exception as _exc:
        _log_swallowed_exception("weekly_retro.post_schicht_handoff:metrics_cache", _exc)

    if already_posted:
        print(f"Schicht handoff for '{s_name}' already posted to {weekly_key}; skipping duplicate.")
        return {
            "weekly_key": weekly_key, "posted": False, "marker": marker,
            "metrics_record": metrics_record, "metrics_cache_path": persisted_cache_path,
        }
    po_absence = None
    try:
        import po_weekly_session as _pws
        eff_sessions = po_sessions_path or _pws.DEFAULT_PO_SESSIONS_PATH
        m_d = re.match(r"^(20\d{2}-\d{2}-\d{2})\b", s_name)
        ref_d = m_d.group(1) if m_d else None
        po_absence = _pws.get_active_po_absence(target_date=ref_d, po_sessions_path=eff_sessions)
    except Exception as _exc:
        _log_swallowed_exception("weekly_retro.post_schicht_handoff:po_away", _exc)
    body = format_schicht_handoff_comment(
        schicht_name=s_name, develop_sha=develop_sha, tier2_mode=tier2_mode, tier2_status=tier2_status,
        delivered=delivered, delivered_sp=delivered_sp, wip=wip, apk_status=apk_status,
        archived_453=archived_453, blockers=blockers, po_absence=po_absence,
    )
    ju.add_comment(weekly_key, body, role=role)
    print(f"Posted lightweight Schicht handoff for '{s_name}' to {weekly_key}.")
    return {
        "weekly_key": weekly_key, "posted": True, "marker": marker, "body": body,
        "po_absence": po_absence, "metrics_record": metrics_record, "metrics_cache_path": persisted_cache_path,
    }


def _extract_sprint_name_from_retro_issue(fields, summary, base, sprint_arg=None, role="coordinator"):
    """Best-effort resolution of the Schicht/Sprint name associated with a per-Schicht retro ticket."""
    if sprint_arg:
        try:
            boards = ju.jira_request(f"{base}/rest/agile/1.0/board", role=role).get("values", [])
            if boards:
                s_obj = ju.resolve_sprint_object(base, boards[0]["id"], sprint_arg=sprint_arg, role=role)
                if s_obj and s_obj.get("name"):
                    return str(s_obj["name"]).strip()
        except Exception as _exc:
            _log_swallowed_exception("weekly_retro._extract_sprint_name_from_retro_issue:735", _exc)
        return str(sprint_arg).strip()

    sprint_field = fields.get("customfield_10020")
    if isinstance(sprint_field, list) and sprint_field:
        for s_item in reversed(sprint_field):
            if isinstance(s_item, dict) and s_item.get("name"):
                return str(s_item["name"]).strip()
    elif isinstance(sprint_field, dict) and sprint_field.get("name"):
        return str(sprint_field["name"]).strip()

    m_schicht = re.search(r"\b(20\d{2}-\d{2}-\d{2}_0\d_[^\s()]+)\b", summary or "")
    if m_schicht:
        return m_schicht.group(1)
    m_sprint = re.search(r"\b(?:Schicht|Sprint)\s+([^\s()]+)", summary or "", re.IGNORECASE)
    if m_sprint:
        return m_sprint.group(1)
    return None


def close_retro_ticket(
    retro_key,
    sprint_arg=None,
    retro_file=None,
    role="coordinator",
    config=None,
    repo_root=None,
):
    """
    REQ-PRO-139.1 / ATT-9800:
    Narrowly guarded auto-close of a completed *per-Schicht* 'Review & Retro' ceremony ticket
    to 'Erledigt' after Ceremony 2 closeout rollup succeeds, preventing Backlog leakage after ATT-9728.

    Hard safety invariants:
      1. Role Guard: Restricted strictly to '--as coordinator' (rejects agent1, agent2, qa).
      2. Weekly Retro Guard: Rejects rolling weekly 'Wochen Review & Retro' tickets (weekly-retro label / KW\\d+).
      3. Ceremony Ticket Guard: Rejects product tickets (Feature/Verbesserung/Bug without dedicated
         per-Schicht Review & Retro summary), subtasks, and Epics.
      4. Rollup Evidence Guard: Requires (a) quantitative metrics scorecard comment on <KEY>,
         (b) non-empty retro deliverable markdown file on disk, and (c) matching
         '[Schicht-Retro-Rollup: ...]' comment on the open rolling 'Wochen Review & Retro' ticket.
    """
    if role != "coordinator":
        print(
            f"ERROR: Role '{role}' is not authorized to close per-Schicht Review & Retro tickets.\n"
            "Closing a per-Schicht Review & Retro ticket is restricted strictly to '--as coordinator' (REQ-PRO-139.1).",
            file=sys.stderr,
        )
        sys.exit(1)

    if config is None:
        config = ju.get_config(role=role)
    base = config["JIRA_URL"].rstrip("/")
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(ju._tools_dir, ".."))

    url = f"{base}/rest/api/2/issue/{retro_key}?fields=summary,issuetype,status,labels,assignee,comment,parent,customfield_10020"
    issue_info = ju.jira_request(url, role=role)
    fields = (issue_info or {}).get("fields", {}) or {}
    summary = str(fields.get("summary") or "")
    itype_obj = fields.get("issuetype") or {}
    itype_name = str(itype_obj.get("name") or "")
    is_subtask = bool(itype_obj.get("subtask", False))

    if ju.is_weekly_retro_ticket(issue_info):
        print(
            f"ERROR: '{retro_key}' ({summary}) is a rolling weekly 'Wochen Review & Retro' ticket.\n"
            "Weekly retro tickets remain under the inviolable Human Decision Gate (Rule 3.1) and cannot be auto-closed.",
            file=sys.stderr,
        )
        sys.exit(1)

    if is_subtask or itype_name.lower() == "epic" or not ju.is_per_schicht_retro_ceremony_ticket(issue_info):
        print(
            f"ERROR: '{retro_key}' ({itype_name}: {summary}) is NOT a dedicated per-Schicht 'Review & Retro' ceremony ticket.\n"
            "Product tickets, subtasks, and Epics remain strictly protected by Rule 3.1 Human Decision Gate.",
            file=sys.stderr,
        )
        sys.exit(1)

    # Evidence 1: Metrics scorecard comment posted on retro_key
    raw_comments = (fields.get("comment") or {}).get("comments") or []
    if not raw_comments:
        try:
            c_res = ju.jira_request(f"{base}/rest/api/2/issue/{retro_key}/comment?maxResults=100", role=role)
            raw_comments = (c_res or {}).get("comments") or []
        except Exception:
            raw_comments = []
    comment_texts = [
        ju.extract_text_from_comment_body(c.get("body", ""))
        for c in raw_comments
    ]
    if not any("Quantitative Sprint Process Metrics" in txt for txt in comment_texts):
        print(
            f"ERROR: Cannot close '{retro_key}' — missing quantitative metrics scorecard comment on the ticket.\n"
            "Run 'python3 tools/jira_util.py --as coordinator sprint-metrics --record --post-to-retro' first.",
            file=sys.stderr,
        )
        sys.exit(1)

    # Evidence 2: Retro markdown deliverable exists and is non-empty
    if retro_file:
        expected_retro_path = retro_file if os.path.isabs(retro_file) else os.path.join(repo_root, retro_file)
    else:
        expected_retro_path = os.path.join(
            repo_root, "docs", "engineering", "retros", f"Sprint_Review_and_Retro_{retro_key}.md"
        )
    if not os.path.isfile(expected_retro_path) or os.path.getsize(expected_retro_path) <= 0:
        print(
            f"ERROR: Cannot close '{retro_key}' — missing or empty retro deliverable '{expected_retro_path}'.\n"
            "Author and roll up the retro deliverable before closing the per-Schicht retro ticket.",
            file=sys.stderr,
        )
        sys.exit(1)

    # Evidence 3: post-weekly-rollup recorded on active rolling Wochen Review & Retro ticket for target ISO week
    sprint_name = _extract_sprint_name_from_retro_issue(fields, summary, base, sprint_arg=sprint_arg, role=role)
    target_week = resolve_target_iso_week(sprint_name=sprint_name)
    weekly_issue = _find_open_weekly_retro_issue(
        target_week, role=role, config=config, require_wochen_prefix=False
    )
    weekly_key = weekly_issue.get("key") if weekly_issue else None
    if not weekly_key:
        print(
            f"ERROR: Cannot close '{retro_key}' — no open rolling 'Wochen Review & Retro' ticket found for {target_week} to verify rollup.",
            file=sys.stderr,
        )
        sys.exit(1)

    try:
        w_comments = _fetch_all_issue_comments(weekly_key, role=role, config=config, api_ver=3)
    except Exception:
        w_comments = []

    expected_retro_filename = os.path.basename(expected_retro_path)
    rollup_verified = False
    rejection_reasons = []
    for c in w_comments:
        ok, reason = _validate_retro_rollup_comment(
            c,
            sprint_name=sprint_name,
            retro_key=retro_key,
            retro_filename=expected_retro_filename,
            config=config,
        )
        if ok:
            rollup_verified = True
            break
        if reason:
            rejection_reasons.append(reason)

    if not rollup_verified:
        sprint_hint = f" for Schicht '{sprint_name}'" if sprint_name else ""
        reason_detail = f" Rejected candidate(s): {'; '.join(rejection_reasons)}." if rejection_reasons else ""
        print(
            f"ERROR: Cannot close '{retro_key}' — rolling Wochen Review & Retro ticket '{weekly_key}' "
            f"lacks a valid Coordinator-authored full '[Schicht-Retro-Rollup: ...]' comment{sprint_hint}.{reason_detail}\n"
            f"Run 'python3 tools/jira_util.py --as coordinator post-weekly-rollup --retro-file {os.path.relpath(expected_retro_path, repo_root)}' first.",
            file=sys.stderr,
        )
        sys.exit(1)

    existing_labels = {str(l).strip().lower() for l in (fields.get("labels") or []) if str(l).strip()}
    if "ceremony" not in existing_labels:
        ju.add_label(retro_key, ["ceremony"], role=role)
    assignee = fields.get("assignee") or {}
    if not (assignee.get("accountId") or assignee.get("name")):
        ju.assign_issue(retro_key, role, role=role)
    closed_ok = ju.transition_issue(retro_key, "erledigt", role=role, inject_context=False, allow_retro_close=True)
    if closed_ok is False:
        print(
            f"ERROR: Failed to transition per-Schicht Review & Retro '{retro_key}' to terminal status 'Erledigt'.",
            file=sys.stderr,
        )
        sys.exit(1)
    print(f"Per-Schicht Review & Retro '{retro_key}' ({summary.strip()}) verified against {weekly_key} and closed.")
    return True

