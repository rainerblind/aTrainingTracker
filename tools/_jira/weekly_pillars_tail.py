"""Modularized Jira subsystem `weekly_pillars_tail` behind `tools/jira_util.py`."""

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

def _parse_weekly_qa_sample_timestamp(file_path):
    """
    Extract a naive local datetime from a weekly QA sample file
    (docs/engineering/qa_audits/weekly_qa_YYYY_KWww.md):
      1. Explicit Markdown header date ('| **Date** | YYYY-MM-DD |' or '**Date**: YYYY-MM-DD')
      2. ISO week encoded in filename (weekly_qa_YYYY_KWww.md -> Sunday of that ISO week)
      3. Filesystem mtime fallback
    """
    fname = os.path.basename(file_path)
    try:
        with open(file_path, "r", encoding="utf-8", errors="replace") as fh:
            head = fh.read(4096)
        m_date = re.search(
            r"(?:\|\s*\*\*Date\*\*\s*\|\s*|\*\*Date\*\*\s*:\s*`?)(\d{4}-\d{2}-\d{2})\b",
            head,
        )
        if m_date:
            return ju.datetime.strptime(m_date.group(1), "%Y-%m-%d")
    except Exception as _exc:
        _log_swallowed_exception("weekly_pillars_tail._parse_weekly_qa_sample_timestamp:20", _exc)

    m_kw = re.match(r"^weekly_qa_(\d{4})_(?:KW|W)(\d{2})\.md$", fname, re.IGNORECASE)
    if m_kw:
        try:
            year, week = int(m_kw.group(1)), int(m_kw.group(2))
            return ju.datetime.fromisocalendar(year, week, 7)
        except Exception as _exc:
            _log_swallowed_exception("weekly_pillars_tail._parse_weekly_qa_sample_timestamp:28", _exc)

    try:
        return ju.datetime.fromtimestamp(os.path.getmtime(file_path))
    except Exception:
        return None


def is_weekly_qa_sample_overdue(qa_dir=None, days_threshold=5, repo_root=None, now=None):
    """
    ATT-9546 / ATT-9902 / ATT-10089 / Rule 3.5:
    Returns True if no weekly_qa_*.md report exists in docs/engineering/qa_audits/ or
    days_threshold (default 5) or more days have elapsed since the latest weekly QA sample report.
    """
    if repo_root is None:
        repo_root = os.path.dirname(os.path.dirname(os.path.abspath(_facade_file())))
    if qa_dir is None:
        qa_dir = os.path.join(repo_root, "docs", "engineering", "qa_audits")

    if not os.path.isdir(qa_dir):
        return True

    qa_files = [
        f for f in os.listdir(qa_dir)
        if f.startswith("weekly_qa_") and f.endswith(".md") and not f.startswith("template_")
    ]
    if not qa_files:
        return True

    latest_date = None
    for f in qa_files:
        dt = _parse_weekly_qa_sample_timestamp(os.path.join(qa_dir, f))
        if dt is not None and (latest_date is None or dt > latest_date):
            latest_date = dt

    if latest_date is None:
        return True

    ref_now = now if now is not None else ju.datetime.now()
    elapsed = (ref_now - latest_date).days
    return elapsed >= days_threshold


WEEKLY_QA_STRATA_ORDER = ("tier-a", "tier-b", "tier-c", "unlabeled")
WEEKLY_QA_SAMPLE_ALGORITHM = "stratified_proportional_min1_per_tier_seeded_v1"
WEEKLY_QA_POOL_ISSUETYPE_IDS = ("10006", "10007", "10008")  # Bug (10006), Feature (10007), Verbesserung/Improvement (10008)
WEEKLY_QA_EXPECTED_ISSUE_TYPES = ("Bug", "Feature", "Verbesserung")


def _weekly_qa_ticket_sort_key(ticket):
    """Deterministic natural Jira key sort tuple so sampling never depends on API pagination order."""
    key = str((ticket or {}).get("key") or "").strip().upper()
    m = re.match(r"^([A-Z]+)-(\d+)$", key)
    if m:
        return (0, m.group(1), int(m.group(2)), key)
    return (1, key, 0, key)


def _extract_weekly_qa_ticket_tier(ticket):
    """Resolve canonical risk tier ('tier-a'|'tier-b'|'tier-c'|'unlabeled') from a Jira issue or flat dict."""
    if not isinstance(ticket, dict):
        return "unlabeled"
    for direct_key in ("tier", "risk_tier"):
        parsed = ju._parse_risk_tier_token(ticket.get(direct_key))
        if parsed in ju.VALID_RISK_TIERS:
            return parsed
    fields = ticket.get("fields") or {}
    parsed_cf = ju._parse_risk_tier_token(fields.get(ju.RISK_TIER_FIELD_ID))
    if parsed_cf in ju.VALID_RISK_TIERS:
        return parsed_cf
    raw_labels = ticket.get("labels") if ticket.get("labels") is not None else fields.get("labels")
    for lbl in (raw_labels or []):
        parsed_lbl = ju._parse_risk_tier_token(lbl)
        if parsed_lbl in ju.VALID_RISK_TIERS:
            return parsed_lbl
    return "unlabeled"


def _weekly_qa_ticket_summary(ticket):
    fields = (ticket.get("fields") or {}) if isinstance(ticket, dict) else {}
    summary = ticket.get("summary") if isinstance(ticket, dict) and ticket.get("summary") is not None else fields.get("summary", "")
    return str(summary or "")


def _weekly_qa_ticket_issuetype(ticket):
    fields = (ticket.get("fields") or {}) if isinstance(ticket, dict) else {}
    it = ticket.get("issuetype") if isinstance(ticket, dict) and ticket.get("issuetype") is not None else fields.get("issuetype")
    if isinstance(it, dict):
        out = {}
        if it.get("id"):
            out["id"] = str(it["id"])
        if it.get("name"):
            out["name"] = str(it["name"])
        return out
    return {"name": str(it)} if isinstance(it, str) and it else {}


def _weekly_qa_ticket_issuetype_label(ticket):
    """Normalize a Jira issue or candidate_pool entry to canonical issue-type label ('Bug'|'Feature'|'Verbesserung'|<other>|'Unknown')."""
    it = _weekly_qa_ticket_issuetype(ticket)
    tid = str(it.get("id") or "").strip()
    name = str(it.get("name") or "").strip()
    if tid == "10006" or name.lower() in ("bug", "fehler"):
        return "Bug"
    if tid == "10007" or name.lower() in ("feature", "new feature", "story"):
        return "Feature"
    if tid == "10008" or name.lower() in ("verbesserung", "improvement"):
        return "Verbesserung"
    return name if name else "Unknown"


def _compute_weekly_qa_issue_type_counts(tickets):
    """Return deterministic per-issue-type counts including expected product types (Bug, Feature, Verbesserung)."""
    counts = {t: 0 for t in WEEKLY_QA_EXPECTED_ISSUE_TYPES}
    extras = {}
    for ticket in (tickets or []):
        lbl = _weekly_qa_ticket_issuetype_label(ticket)
        if lbl in counts:
            counts[lbl] += 1
        else:
            extras[lbl] = extras.get(lbl, 0) + 1
    for k in sorted(extras):
        counts[k] = extras[k]
    return counts


def _find_missing_weekly_qa_issue_types(issue_type_counts, population_size):
    """Return expected issue types with count 0 when population > 0 and at least one typed item exists."""
    if not population_size or not isinstance(issue_type_counts, dict):
        return []
    typed_total = sum(int(v or 0) for k, v in issue_type_counts.items() if k != "Unknown")
    if typed_total <= 0:
        return []
    return [t for t in WEEKLY_QA_EXPECTED_ISSUE_TYPES if int(issue_type_counts.get(t) or 0) == 0]


def _resolve_strict_iso_week(week=None, now=None):
    """Validate explicit YYYY-KWww/YYYY-Www week strings strictly (no silent today fallback)."""
    if week is None:
        ref_dt = now if now is not None else ju.datetime.now()
        iso_y, iso_w, _ = ref_dt.isocalendar()
        return f"{iso_y}-KW{iso_w:02d}", iso_y, iso_w
    m = re.fullmatch(r"(\d{4})-(?:KW|W)(0[1-9]|[1-4]\d|5[0-3])", str(week).strip(), re.IGNORECASE)
    if not m:
        raise ValueError(f"Invalid ISO week '{week}' (expected YYYY-KWww).")
    iso_y, iso_w = int(m.group(1)), int(m.group(2))
    ju.date.fromisocalendar(iso_y, iso_w, 1)
    return f"{iso_y}-KW{iso_w:02d}", iso_y, iso_w


def _build_weekly_qa_pool_jql(week_start, week_end):
    """Build JQL selecting ISO-week resolved Erledigt tickets plus active Final Review (Human) tickets in-window.
    Uses numeric issue-type IDs (10006=Bug, 10007=Feature, 10008=Verbesserung/Improvement) so localized
    display names ('Verbesserung') never silently match 0 rows in Cloud v3 JQL (ATT-11002 / Q52-01).
    Caveat: Final Review (Human) uses updated in [week_start, week_end), so Monday 05:00 archive-po-acceptance
    or post-week comments shift updated into next week; run draw-weekly-qa-sample before archive-po-acceptance."""
    ids_csv = ", ".join(WEEKLY_QA_POOL_ISSUETYPE_IDS)
    return (
        f'project = ATT AND issuetype in ({ids_csv}) '
        f'AND ((status = "Erledigt" AND resolved >= "{week_start}" AND resolved < "{week_end}") '
        f'OR (status = "Final Review (Human)" AND updated >= "{week_start}" AND updated < "{week_end}")) '
        'ORDER BY key ASC'
    )


def select_stratified_weekly_qa_sample(tickets, seed=None, sample_rate=0.05, min_sample=5, now=None):
    """
    ATT-10186 / ATT-10505: Deterministic seeded stratified weekly QA sample across
    tier-a/tier-b/tier-c (plus unlabeled), excluding ceremony retro tickets into a
    separate compliance pool and returning the full candidate pool for reproducibility.
    """
    ref_now = now if now is not None else ju.datetime.now()
    if seed is None:
        iso_year, iso_week, _ = ref_now.isocalendar()
        resolved_seed = int(f"{iso_year}{iso_week:02d}")
    else:
        resolved_seed = seed

    strata = {tier: [] for tier in WEEKLY_QA_STRATA_ORDER}
    ceremony_raw = []
    for ticket in (tickets or []):
        if ju.is_ceremony_retro_ticket(ticket):
            ceremony_raw.append(ticket)
        else:
            strata[_extract_weekly_qa_ticket_tier(ticket)].append(ticket)
    for tier in WEEKLY_QA_STRATA_ORDER:
        strata[tier].sort(key=_weekly_qa_ticket_sort_key)
    ceremony_raw.sort(key=_weekly_qa_ticket_sort_key)

    total_n = sum(len(strata[t]) for t in WEEKLY_QA_STRATA_ORDER)
    min_req, rate = max(0, int(min_sample)), float(sample_rate)
    target_size = 0 if total_n == 0 else min(total_n, max(min_req, math.ceil(total_n * rate)))

    alloc = {tier: 0 for tier in WEEKLY_QA_STRATA_ORDER}
    non_empty = [t for t in WEEKLY_QA_STRATA_ORDER if strata[t]]
    if target_size > 0 and non_empty:
        if target_size <= len(non_empty):
            for t in sorted(non_empty, key=lambda x: (-len(strata[x]), WEEKLY_QA_STRATA_ORDER.index(x)))[:target_size]:
                alloc[t] = 1
        else:
            for t in non_empty:
                alloc[t] = 1
            remaining = target_size - sum(alloc.values())
            if remaining > 0:
                cap = {t: len(strata[t]) - alloc[t] for t in non_empty}
                ideal_extra = {t: max(0.0, (target_size * len(strata[t]) / total_n) - alloc[t]) for t in non_empty}
                ideal_sum, cap_sum = sum(ideal_extra.values()), sum(cap.values())
                raw_extra = {
                    t: (remaining * (ideal_extra[t] / ideal_sum) if ideal_sum > 0 else (remaining * (cap[t] / cap_sum) if cap_sum > 0 else 0.0))
                    for t in non_empty
                }
                remainder = {}
                for t in non_empty:
                    add = min(cap[t], math.floor(raw_extra[t]))
                    alloc[t] += add
                    remainder[t] = raw_extra[t] - add
                rem_left = target_size - sum(alloc.values())
                while rem_left > 0:
                    eligible = [t for t in non_empty if alloc[t] < len(strata[t])]
                    if not eligible:
                        break
                    best_tier = max(eligible, key=lambda t: (remainder[t], len(strata[t]) - alloc[t], len(strata[t]), -WEEKLY_QA_STRATA_ORDER.index(t)))
                    alloc[best_tier] += 1
                    remainder[best_tier] -= 1.0
                    rem_left -= 1

    rng = random.Random(resolved_seed)
    selected_items = []
    for t in WEEKLY_QA_STRATA_ORDER:
        if alloc[t] <= 0:
            continue
        drawn = sorted(rng.sample(strata[t], alloc[t]), key=_weekly_qa_ticket_sort_key)
        selected_items.extend({"key": str((i or {}).get("key") or ""), "tier": t, "summary": _weekly_qa_ticket_summary(i)} for i in drawn)

    candidate_pool = sorted(
        [{"key": str((i or {}).get("key") or ""), "tier": t, "issuetype": _weekly_qa_ticket_issuetype(i), "summary": _weekly_qa_ticket_summary(i)} for t in WEEKLY_QA_STRATA_ORDER for i in strata[t]],
        key=_weekly_qa_ticket_sort_key,
    )
    ceremony_pool = [{"key": str((i or {}).get("key") or ""), "summary": _weekly_qa_ticket_summary(i)} for i in ceremony_raw]
    ceremony_sample = random.Random(f"{resolved_seed}-ceremony").sample(ceremony_pool, 1) if ceremony_pool else []
    reported_tiers = [t for t in WEEKLY_QA_STRATA_ORDER if t != "unlabeled" or strata["unlabeled"]]
    issue_type_counts = _compute_weekly_qa_issue_type_counts(candidate_pool)
    return {
        "seed": resolved_seed, "algorithm": WEEKLY_QA_SAMPLE_ALGORITHM, "population_size": total_n,
        "sample_rate": rate, "min_sample": min_req, "target_sample_size": target_size,
        "tier_counts": {t: len(strata[t]) for t in reported_tiers},
        "issue_type_counts": issue_type_counts,
        "allocated_counts": {t: alloc[t] for t in reported_tiers},
        "selected": selected_items, "selected_keys": [e["key"] for e in selected_items],
        "candidate_pool": candidate_pool, "ceremony_excluded_count": len(ceremony_pool),
        "ceremony_pool": ceremony_pool, "ceremony_sample": ceremony_sample,
    }


def build_weekly_qa_sample_description(week_label, qa_target, sample_info=None, week_start=None, week_end=None, finalized=False):
    """Build the Weekly Second-Vendor QA Sample Jira brief with stratified >=5% sample, ceremony isolation & full pool persistence."""
    info = sample_info or {}
    seed = info.get("seed")
    algorithm = info.get("algorithm") or WEEKLY_QA_SAMPLE_ALGORITHM
    pop_n, target_k = int(info.get("population_size") or 0), int(info.get("target_sample_size") or 0)
    tier_counts, alloc_counts = info.get("tier_counts") or {}, info.get("allocated_counts") or {}
    issue_type_counts = info.get("issue_type_counts")
    selected = info.get("selected") or []
    raw_pool = info.get("candidate_pool")
    if issue_type_counts is None and isinstance(raw_pool, list) and len(raw_pool) == pop_n and pop_n > 0:
        issue_type_counts = _compute_weekly_qa_issue_type_counts(raw_pool)
    ceremony_pool, ceremony_sample = info.get("ceremony_pool") or [], info.get("ceremony_sample") or []

    tier_summary = ", ".join(f"`{t}`={tier_counts.get(t, 0)}" for t in ("tier-a", "tier-b", "tier-c") + (("unlabeled",) if tier_counts.get("unlabeled", 0) > 0 else ()))
    alloc_summary = ", ".join(f"`{t}`={alloc_counts.get(t, 0)}" for t in ("tier-a", "tier-b", "tier-c") + (("unlabeled",) if alloc_counts.get("unlabeled", 0) > 0 else ()))
    issue_type_line = ""
    if isinstance(issue_type_counts, dict) and issue_type_counts:
        ordered_it_keys = [k for k in WEEKLY_QA_EXPECTED_ISSUE_TYPES if k in issue_type_counts] + [
            k for k in sorted(issue_type_counts) if k not in WEEKLY_QA_EXPECTED_ISSUE_TYPES and int(issue_type_counts.get(k) or 0) > 0
        ]
        it_summary = ", ".join(f"`{k}`={int(issue_type_counts.get(k) or 0)}" for k in ordered_it_keys)
        missing_types = _find_missing_weekly_qa_issue_types(issue_type_counts, pop_n)
        missing_note = f" *(warning: 0 {', '.join(missing_types)} tickets in pool)*" if missing_types else ""
        issue_type_line = f"  * *Issue Types (`N={pop_n}`)*: {it_summary}{missing_note}\n"
    ceremony_line = ""
    if ceremony_pool:
        c_keys = ", ".join(c["key"] for c in ceremony_pool)
        c_pick = ", ".join(f"{c['key']}" + (f" ({c['summary']})" if c.get("summary") else "") for c in ceremony_sample) or "None"
        ceremony_line = f"  * *Excluded Ceremony Pool (`M={len(ceremony_pool)}`, separate compliance check)*: {c_keys} | *Ceremony Sample*: {c_pick}\n"
    draw_cmd = f"python3 tools/jira_util.py --as qa draw-weekly-qa-sample --week {week_label} --ticket <KEY> --persist"

    if pop_n > 0 and selected:
        picks_lines = "\n".join(
            f"  ** `{e['key']}` (`{e['tier']}`)" + (f" — {e['summary']}" if e.get("summary") else "") for e in selected
        )
        if isinstance(raw_pool, list) and len(raw_pool) == pop_n:
            pool_line = f"  * *Full Candidate Pool (`N={pop_n}`)*: " + ", ".join(f"{e['key']} ({e['tier']})" for e in raw_pool) + "\n"
        else:
            got_n = len(raw_pool) if isinstance(raw_pool, list) else 0
            pool_line = f"  * *Full Candidate Pool (`N={pop_n}`)*: Unavailable/incomplete (`{got_n}/{pop_n}` candidates provided); run `{draw_cmd}` to persist.\n"
        sample_heading = "Finalized Audit-Time Sample" if finalized else "Provisional Creation-Time Preview (re-draw at audit time / post-week-close)"
        finalize_note = "" if finalized else f"  * *Audit-Time Finalization (`Q50-06`)*: Before auditing, run `{draw_cmd}` so late-week `resolved` and `Final Review (Human)` tickets are included.\n"
        sample_block = (
            f"  * *Population (`N={pop_n}`)*: {tier_summary}\n"
            f"{issue_type_line}"
            f"  * *Sample Size (`max(5, ceil(0.05 * N)) = {target_k}`)*: {alloc_summary}\n"
            f"  * *Seed & Algorithm*: `seed={seed}`, `algorithm={algorithm}` (key-sorted per stratum, >=1 per non-empty tier, largest-remainder proportional allocation, `random.Random(seed).sample`)\n"
            f"  * *{sample_heading}*:\n{picks_lines}\n"
            f"{pool_line}"
            f"{ceremony_line}{finalize_note}"
        )
    else:
        window_note = f" (`{week_start}` .. `{week_end}`)" if week_start and week_end else ""
        sample_block = (
            f"  * *Formula*: `max(5, ceil(0.05 * N))` (>= 5%, minimum 5 tickets across `tier-a`, `tier-b`, `tier-c`, or all `N` if `N < 5`) + **1 process check**.\n"
            f"  * *Seed & Algorithm*: `seed={seed}`, `algorithm={algorithm}` (key-sorted per stratum, >=1 per non-empty tier, largest-remainder proportional allocation, `random.Random(seed).sample`).\n"
            f"  * *Provisional Pool at Creation*{window_note}: `N=0` completed product tickets matched at generation time; finalize at audit time via `{draw_cmd}` or `jira_util.select_stratified_weekly_qa_sample(tickets, seed={seed})` against the final `{week_label}` `resolved` + `Final Review (Human)` pool.\n"
            f"{ceremony_line}"
        )

    return (
        f"h2. Mandatory Weekly Second-Vendor QA Sample ({week_label})\n"
        f"*Cadence*: Weekly independent QA sample per ASPICE Governance Rule 3.5 (`ATT-9546`, `ATT-9902`, `ATT-10186`, `ATT-10505`).\n"
        "*Auditor Vendor*: Anthropic Claude (`claude-sonnet-5-5-high` / `claude-opus-5-5-high`), "
        "falling back to Google Gemini ONLY if Claude weekly quota is exhausted (with explicit `quota_probe` & deviation tag).\n\n"
        "h3. Scope & Execution Protocol (SUP.1.BP1 / SUP.1.BP2 / SUP.1.BP4)\n"
        f"1. *Spawn Independent Second-Vendor Auditor*: Launch Anthropic Claude via `agentapi new-conversation --model=claude-sonnet-5-5-high` "
        "and record `conv_id` + verified `planModel` from `agentapi get-conversation-metadata <conv_id>` (ATT-8426 / ATT-9902).\n"
        f"2. *Stratified >=5% Sample Selection (min 5 across `tier-a`/`tier-b`/`tier-c` + 1 process check)* from `{week_label}`:\n"
        f"{sample_block}"
        "  * *Plus 1 Process Check*: e.g., `Rule 2.7` allowlist, Stage 6 `[STAGE6-PROVENANCE]` / fallback honesty, `close-retro` rollup routing, or `po_sessions.jsonl`.\n"
        "3. *Forensic Cross-Check*: Independently verify Jira workflow/changelog, git commits/diffs, `auto_gate.py` SHA-256 bundles (`verify_ticket_evidence_bundle`), JUnit summary/XML totals, and `[STAGE6-PROVENANCE]` tags.\n"
        f"4. *Archive Report*: Record the seed, algorithm, population, per-tier & per-issue-type counts, full candidate pool reference, unedited findings, vendor, model, `conv_id`, `planModel`, and ticket links in `{qa_target}`.\n"
        "5. *Remediation (CL1/CL2 Pragmatism Filter — `Rule 3.5`, `ATT-10666`)*: Auto-file net-new Jira tickets (deduplicated against open `ATT-232` / `ATT-9494` / `ATT-10406` tickets) ONLY for (a) real functional/stability/security defects OR (b) hard ASPICE CL1/CL2 compliance blockers (traceability break, bypassed gate/role separation, release-gate integrity flaw). Log non-blocking CL3–CL5 polish, formatting nits, or one-off telemetry tweaks as concise 1-line observations in `Wochen Review & Retro` (escalating to a Jira ticket only at the `ATT-10410` 3-Strikes threshold).\n"
    )


def ensure_weekly_qa_sample_ticket(role="coordinator", force=False):
    """ATT-9546 / ATT-10186 / ATT-10505: Ensure one open Weekly QA Sample ticket under ATT-232 when overdue (>=5d)."""
    if not force and not ju.is_weekly_qa_sample_overdue():
        print("Weekly Second-Vendor QA Sample is not overdue (< 5 days).")
        return None
    config = ju.get_config(role=role)
    jql = (
        'project = ATT AND parent = ATT-232 AND status != "Erledigt" '
        'AND (labels = "weekly-qa-sample" OR summary ~ "Weekly Second-Vendor QA Sample" '
        'OR summary ~ "Weekly QA Sample") ORDER BY created DESC'
    )
    for issue in ju.paged_jql_search(jql, ["summary", "status", "labels"], role=role, config=config):
        fields = issue.get("fields", {}) or {}
        summary = fields.get("summary", "")
        labels = [str(lbl).lower() for lbl in (fields.get("labels") or [])]
        if "weekly-qa-sample" in labels or ("qa sample" in summary.lower() and "weekly" in summary.lower()):
            print(f"Weekly Second-Vendor QA Sample ticket already open: {issue['key']} — {summary} [{fields.get('status', {}).get('name', 'Unknown')}]")
            return issue["key"]

    now_dt = ju.datetime.now()
    iso_year, iso_week, _ = now_dt.isocalendar()
    week_label = f"{iso_year}-KW{iso_week:02d}"
    week_start_dt = ju.datetime.fromisocalendar(iso_year, iso_week, 1)
    week_start, week_end = week_start_dt.strftime("%Y-%m-%d"), (week_start_dt + timedelta(days=7)).strftime("%Y-%m-%d")
    sample_seed = int(f"{iso_year}{iso_week:02d}")
    qa_target = f"docs/engineering/qa_audits/weekly_qa_{iso_year}_KW{iso_week:02d}.md"
    try:
        candidates = ju.paged_jql_search(
            _build_weekly_qa_pool_jql(week_start, week_end),
            ["summary", "status", "issuetype", "labels", ju.RISK_TIER_FIELD_ID, "resolutiondate", "updated"],
            role=role, config=config,
        ) or []
    except Exception:
        candidates = []

    sample_info = select_stratified_weekly_qa_sample(candidates, seed=sample_seed, now=now_dt)
    desc = build_weekly_qa_sample_description(week_label=week_label, qa_target=qa_target, sample_info=sample_info, week_start=week_start, week_end=week_end, finalized=False)
    new_key = ju.create_issue(
        summary=f"Weekly Second-Vendor QA Sample ({week_label})", description=desc, issuetype_id="Verbesserung",
        parent_key="ATT-232", role=role, add_to_sprint=False,
        labels=["process", "qa-sample", "weekly-qa-sample", "dual-vendor", "weekly-review", "tier-c"],
        rank_top=True, points=2.0,
    )
    print(f"Created Weekly Second-Vendor QA Sample ticket {new_key} ({week_label}) ranked at top of backlog.")
    return new_key


def draw_weekly_qa_sample(week=None, ticket_key=None, role="qa", seed=None, sample_rate=0.05, min_sample=5, out_meta=None, persist_jira=False, now=None):
    """ATT-10505 (Q50-06): Draw/finalize weekly QA sample at audit time / post-week-close using resolved + Final Review (Human), excluding ceremony tickets and persisting full pool."""
    if persist_jira and not (ticket_key and str(ticket_key).strip()):
        raise ValueError("--persist / persist_jira=True requires a non-empty --ticket <KEY>.")
    week_label, iso_year, iso_week = _resolve_strict_iso_week(week=week, now=now)
    week_start_dt = ju.datetime.fromisocalendar(iso_year, iso_week, 1)
    week_start, week_end = week_start_dt.strftime("%Y-%m-%d"), (week_start_dt + timedelta(days=7)).strftime("%Y-%m-%d")
    sample_seed = int(seed) if seed is not None else int(f"{iso_year}{iso_week:02d}")
    qa_target = f"docs/engineering/qa_audits/weekly_qa_{iso_year}_KW{iso_week:02d}.md"
    config = ju.get_config(role=role)
    candidates = ju.paged_jql_search(
        _build_weekly_qa_pool_jql(week_start, week_end),
        ["summary", "status", "issuetype", "labels", ju.RISK_TIER_FIELD_ID, "resolutiondate", "updated"],
        role=role, config=config,
    ) or []
    sample_info = select_stratified_weekly_qa_sample(candidates, seed=sample_seed, sample_rate=sample_rate, min_sample=min_sample, now=week_start_dt)
    desc = build_weekly_qa_sample_description(week_label=week_label, qa_target=qa_target, sample_info=sample_info, week_start=week_start, week_end=week_end, finalized=True)
    meta = {"week": week_label, "window": {"start": week_start, "end": week_end}, "drawn_at_utc": ju.datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"), "qa_target": qa_target, **sample_info}
    if out_meta:
        os.makedirs(os.path.dirname(os.path.abspath(out_meta)), exist_ok=True)
        with open(out_meta, "w", encoding="utf-8") as fh:
            json.dump(meta, fh, indent=2, ensure_ascii=False)
    if persist_jira and ticket_key:
        ju.update_issue_description(ticket_key, desc, role=role)
    return meta


_BETA_BUMP_COMMIT_RE = re.compile(r"^(?:chore\((?:beta|baseline)\)|ATT-\d+):\s*bump\s+versionCode\b", re.IGNORECASE)


def _get_latest_beta_tag_info(repo_root=None):
    """REQ-PRO-144.1: Returns (tag_name, naive_local_datetime) for latest beta/* tag via %(creatordate:unix)."""
    if repo_root is None:
        repo_root = os.path.dirname(os.path.dirname(os.path.abspath(_facade_file())))
    try:
        res = subprocess.run(
            ["git", "for-each-ref", "--sort=-creatordate", "--format=%(refname:short) %(creatordate:unix)", "refs/tags/beta/*"],
            cwd=repo_root, capture_output=True, text=True, timeout=10,
        )
        if res.returncode == 0:
            for line in res.stdout.splitlines():
                parts = line.strip().rsplit(" ", 1)
                if len(parts) == 2 and parts[1].isdigit():
                    return parts[0], ju.datetime.fromtimestamp(int(parts[1]))
    except Exception as _exc:
        _log_swallowed_exception("weekly_pillars_tail._get_latest_beta_tag_info:386", _exc)
    return None


def _has_substantive_commits_since_tag(tag_name, repo_root=None, target_ref="develop"):
    """REQ-PRO-144.1: Returns True iff <tag_name>..<target_ref> has non-merge commits beyond bump versionCode."""
    if repo_root is None:
        repo_root = os.path.dirname(os.path.dirname(os.path.abspath(_facade_file())))
    for ref in (target_ref, "HEAD"):
        try:
            res = subprocess.run(
                ["git", "log", "--no-merges", "--format=%s", f"{tag_name}..{ref}"],
                cwd=repo_root, capture_output=True, text=True, timeout=10,
            )
            if res.returncode == 0:
                return any(ln.strip() and not _BETA_BUMP_COMMIT_RE.match(ln.strip()) for ln in res.stdout.splitlines())
        except Exception as _exc:
            _log_swallowed_exception("weekly_pillars_tail._has_substantive_commits_since_tag:403", _exc)
    return True


def is_weekly_play_store_beta_overdue(days_threshold=5, repo_root=None, now=None, has_new_commits_fn=None):
    """REQ-PRO-144.1 / ATT-9982 / ATT-10089: True if no beta/* tag exists or (new ISO week or >= days_threshold [default 5]) with substantive develop commits."""
    if repo_root is None:
        repo_root = os.path.dirname(os.path.dirname(os.path.abspath(_facade_file())))
    latest = _get_latest_beta_tag_info(repo_root=repo_root)
    if latest is None:
        return True
    latest_tag, latest_dt = latest
    ref_now = now if now is not None else ju.datetime.now()
    new_iso_week = ref_now.isocalendar()[:2] > latest_dt.isocalendar()[:2]
    elapsed_overdue = (ref_now - latest_dt).days >= days_threshold
    if not new_iso_week and not elapsed_overdue:
        return False
    commits_checker = has_new_commits_fn or _has_substantive_commits_since_tag
    return bool(commits_checker(latest_tag, repo_root))


def ensure_weekly_play_store_beta_ticket(role="coordinator", force=False):
    """
    REQ-PRO-144.1 / ATT-9982 / ATT-10162 (Option A):
    Idempotently creates one PO-gated Play Store Open Testing Release ticket in the Product Backlog
    (add_to_sprint=False, tier='tier-a', awaiting PO move to Vom PO Freigegeben ID 447).
    Explicitly omits 'human-execution' at creation so pack-sprint pulls it once PO moves it to 447;
    executing Schicht agent adds 'human-execution' via route-po-action only after local AAB staging.
    Deduplicates both open tickets and already-closed current-ISO-week tickets.
    """
    if not force and not ju.is_weekly_play_store_beta_overdue():
        print("Weekly Play Store Open Testing Release is not overdue (< 5 days / current ISO week or no substantive develop commits).")
        return None

    iso_year, iso_week, _ = ju.datetime.now().isocalendar()
    week_label = f"{iso_year}-KW{iso_week:02d}"
    config = ju.get_config(role=role)
    jql = (
        f'project = ATT AND parent = ATT-232 AND (status != "Erledigt" OR summary ~ "{week_label}") '
        'AND (labels = "weekly-play-store-beta" OR summary ~ "Play Store Open Testing Release") '
        'ORDER BY created DESC'
    )
    existing = ju.paged_jql_search(jql, ["summary", "status", "labels"], role=role, config=config)
    for issue in existing:
        fields = issue.get("fields", {}) or {}
        summary = fields.get("summary", "")
        labels = [str(lbl).lower() for lbl in (fields.get("labels") or [])]
        if "weekly-play-store-beta" in labels or ("play store" in summary.lower() and "open testing" in summary.lower()):
            status = fields.get("status", {}).get("name", "Unknown")
            print(f"Weekly Play Store Open Testing Release ticket already exists: {issue['key']} — {summary} [{status}]")
            return issue["key"]

    summary = f"Play Store Open Testing Release ({week_label})"
    desc = (
        f"h2. Weekly PO-Approved Play Store Open Testing (Beta) Release ({week_label})\n"
        "*Governance*: Product Backlog item awaiting explicit PO move to `Vom PO Freigegeben` (ID `447`) before Schicht execution (REQ-PRO-144 / ATT-9982 / ATT-10162 Option A). "
        "Does NOT carry `human-execution` while in Backlog / `447` so `pack-sprint` pulls it once approved. "
        "Builds locally signed AAB from `develop` -> PO Play Console Open Testing (`beta`) upload handoff; never touches `production` track or global Store Listing.\n\n"
        "h3. Executing Schicht Agent Runbook (Option A: Local Signed AAB Build + PO Handoff)\n"
        "1. In a `Workspace: \"share\"` subagent lane (linked secondary git worktree; primary checkout holds `sprint/<SCHICHT>` so local `develop` is free), check out clean local `develop` (`git checkout develop`; pass `--allow-non-develop` on detached HEAD only if `develop` is checked out elsewhere) and run `stage-beta-bundle` under `parallel_sprint_lock.py`:\n"
        "   `python3 tools/parallel_sprint_lock.py --timeout 1800 --cmd-timeout 900 -- python3 tools/baseline_manager.py stage-beta-bundle --schicht \"<SCHICHT_NAME>\" --ticket <TICKET_KEY> --json`\n"
        "   (Resolves primary worktree via `--git-common-dir`, fails closed on missing/default `secrets.properties` or missing `app/google-services.json`/`release.properties`/`keyStore`, ephemerally hydrates missing gitignored configs with `0600` permissions + `finally:` cleanup, runs `check_secrets_hygiene.py`, `beta-release-plan`, `bump-version-code`, `./gradlew :app:bundleRelease -PbetaVersionName=...`, verifies `ATRAININ.(RSA|SF)` signature, generates `<= 500`-char `whatsnew-en-US`, commits `<TICKET_KEY>: bump versionCode to <VC> for <BETA_TAG>`, tags `beta/<YYYY-MM-DD>_<SCHICHT_SLUG>`, and archives `app-release.aab`, `mapping.txt`, `whatsnew-en-US`, and `beta_release_evidence.json` under `~/.cache/att_beta_bundles/` with `latest` symlink.)\n"
        "2. Inspect `beta_release_evidence.json` (and its `jira_handoff_comment` field) and post a structured Jira comment onto `<TICKET_KEY>` containing exact local paths (`app-release.aab`, `mapping.txt`), `versionName`/`versionCode`, `beta_tag`, Play Store release name, and copy-pasteable What's New text:\n"
        "   `python3 tools/jira_util.py --as agent1 comment <TICKET_KEY> \"<structured handoff comment>\"`\n"
        "3. Hand off to PO in `Bereit für PO Abnahme` (`453`) for manual Play Console Open Testing upload (applies `human-execution` + assigns `human`):\n"
        "   `python3 tools/jira_util.py --as coordinator route-po-action <TICKET_KEY>`\n"
    )
    new_key = ju.create_issue(
        summary=summary, description=desc, issuetype_id="Verbesserung", parent_key="ATT-232",
        role=role, add_to_sprint=False, priority="Medium",
        labels=["process", "release", "weekly-play-store-beta", "weekly-review", "tier-a"],
        rank_top=True, points=1.0, tier="tier-a",
    )
    print(f"Created Weekly Play Store Open Testing Release ticket {new_key} ({week_label}) ranked at top of backlog.")
    return new_key


DEFAULT_WEEKLY_REDDIT_SUBREDDITS = (
    "cycling",
    "bicycling",
    "velo",
    "running",
    "triathlon",
    "strava",
    "garmin",
    "Polarfitness",
    "polar",
    "AndroidApps",
    "fossdroid",
)


_WEEKLY_REDDIT_SCAN_SUMMARY_RE = re.compile(
    r"^weekly\s+read-only\s+reddit\b.*\(\d{4}-(?:kw|w)\d{2}\)",
    re.IGNORECASE,
)


def _resolve_weekly_reddit_subreddits(subreddits=None):
    """Return normalized 'r/<sub_name>' entries from explicit list, env override, or defaults."""
    if subreddits is None:
        env_raw = os.environ.get("ATT_WEEKLY_REDDIT_SUBREDDITS", "").strip()
        raw_items = [s for s in env_raw.split(",") if s.strip()] if env_raw else list(DEFAULT_WEEKLY_REDDIT_SUBREDDITS)
    elif isinstance(subreddits, str):
        raw_items = [s for s in subreddits.split(",") if s.strip()]
    else:
        raw_items = list(subreddits)

    resolved = []
    seen = set()
    for item in raw_items:
        clean = re.sub(r"^/?r/", "", str(item).strip(), flags=re.IGNORECASE).strip("/")
        if not clean:
            continue
        norm_key = clean.lower()
        if norm_key not in seen:
            seen.add(norm_key)
            resolved.append(f"r/{clean}")
    return resolved


def _parse_weekly_reddit_scan_timestamp(file_path):
    """
    Extract a naive local datetime from a weekly Reddit community report
    (docs/engineering/community/weekly_reddit_YYYY-KWww.md):
      1. Explicit Markdown header date ('| **Date** | YYYY-MM-DD |' or '**Date**: YYYY-MM-DD')
      2. Embedded YYYY-MM-DD date in filename (weekly_reddit_YYYY-MM-DD.md)
      3. ISO week encoded in filename (weekly_reddit_YYYY-KWww.md -> Sunday of that ISO week)
      4. Filesystem mtime fallback
    """
    fname = os.path.basename(file_path)
    try:
        with open(file_path, "r", encoding="utf-8", errors="replace") as fh:
            head = fh.read(4096)
        m_date = re.search(
            r"(?:\|\s*\*\*(?:Date|Timestamp)\*\*\s*\|\s*|\*\*(?:Date|Timestamp)\*\*\s*:\s*`?)(\d{4}-\d{2}-\d{2})\b",
            head,
        )
        if m_date:
            return ju.datetime.strptime(m_date.group(1), "%Y-%m-%d")
    except Exception as _exc:
        _log_swallowed_exception("weekly_pillars_tail._parse_weekly_reddit_scan_timestamp:544", _exc)

    m_fdate = re.match(r"^weekly_reddit_(\d{4}-\d{2}-\d{2})\.md$", fname, re.IGNORECASE)
    if m_fdate:
        try:
            return ju.datetime.strptime(m_fdate.group(1), "%Y-%m-%d")
        except Exception as _exc:
            _log_swallowed_exception("weekly_pillars_tail._parse_weekly_reddit_scan_timestamp:551", _exc)

    m_kw = re.match(r"^weekly_reddit_(\d{4})[-_](?:KW|W)(\d{2})\.md$", fname, re.IGNORECASE)
    if m_kw:
        try:
            year, week = int(m_kw.group(1)), int(m_kw.group(2))
            return ju.datetime.fromisocalendar(year, week, 7)
        except Exception as _exc:
            _log_swallowed_exception("weekly_pillars_tail._parse_weekly_reddit_scan_timestamp:559", _exc)

    try:
        return ju.datetime.fromtimestamp(os.path.getmtime(file_path))
    except Exception:
        return None


def is_weekly_reddit_scan_overdue(community_dir=None, days_threshold=5, repo_root=None, now=None):
    """
    REQ-PRO-145 / ATT-10061 / ATT-10089:
    Returns True if no weekly_reddit_*.md report exists in docs/engineering/community/ or
    days_threshold (default 5) or more days have elapsed since the latest weekly Reddit scan report.
    """
    if repo_root is None:
        repo_root = os.path.dirname(os.path.dirname(os.path.abspath(_facade_file())))
    if community_dir is None:
        community_dir = os.path.join(repo_root, "docs", "engineering", "community")

    if not os.path.isdir(community_dir):
        return True

    report_files = [
        f for f in os.listdir(community_dir)
        if f.startswith("weekly_reddit_") and f.endswith(".md") and not f.startswith("template_")
    ]
    if not report_files:
        return True

    latest_date = None
    for f in report_files:
        dt = _parse_weekly_reddit_scan_timestamp(os.path.join(community_dir, f))
        if dt is not None and (latest_date is None or dt > latest_date):
            latest_date = dt

    if latest_date is None:
        return True

    ref_now = now if now is not None else ju.datetime.now()
    elapsed = (ref_now - latest_date).days
    return elapsed >= days_threshold


def ensure_weekly_reddit_scan_ticket(role="coordinator", force=False, subreddits=None):
    """
    REQ-PRO-145 / ATT-10061 / ATT-10089:
    Ensures one deduplicated Weekly Read-Only Reddit Community & Product-Idea Scan ticket
    exists under Epic ATT-2273 when overdue (>= 5 days since latest
    docs/engineering/community/weekly_reddit_*.md), ranked at rank-top in Product Backlog
    (add_to_sprint=False, tier-c). Evaluates local overdue status before querying Jira.
    """
    if not force and not ju.is_weekly_reddit_scan_overdue():
        print("Weekly Read-Only Reddit Community Scan is not overdue (< 5 days).")
        return None

    iso_year, iso_week, _ = ju.datetime.now().isocalendar()
    week_label = f"{iso_year}-KW{iso_week:02d}"
    today_str = ju.datetime.now().strftime("%Y-%m-%d")
    config = ju.get_config(role=role)
    jql = (
        f'project = ATT AND parent = ATT-2273 AND (status != "Erledigt" OR summary ~ "{week_label}") '
        'AND (labels = "weekly-reddit-scan" OR summary ~ "Weekly Read-Only Reddit Community") '
        'ORDER BY created DESC'
    )
    existing = ju.paged_jql_search(jql, ["summary", "status", "labels", "issuetype"], role=role, config=config)
    for issue in existing:
        fields = issue.get("fields", {}) or {}
        summary = str(fields.get("summary") or "").strip()
        labels = [str(lbl).lower() for lbl in (fields.get("labels") or [])]
        issuetype_name = str((fields.get("issuetype") or {}).get("name") or "").strip().lower()
        is_canonical_recurring_summary = (
            summary.lower().startswith("weekly read-only reddit community")
            or bool(_WEEKLY_REDDIT_SCAN_SUMMARY_RE.match(summary))
        )
        if "weekly-reddit-scan" in labels or (
            is_canonical_recurring_summary and issuetype_name not in ("feature", "bug")
        ):
            status = fields.get("status", {}).get("name", "Unknown")
            print(f"Weekly Read-Only Reddit Community Scan ticket already exists: {issue['key']} — {summary} [{status}]")
            return issue["key"]

    target_subs = _resolve_weekly_reddit_subreddits(subreddits=subreddits)
    subs_display = ", ".join(f"`{sub}`" for sub in target_subs)
    report_target = f"docs/engineering/community/weekly_reddit_{week_label}.md"
    summary = f"Weekly Read-Only Reddit Community & Product-Idea Scan ({week_label})"
    desc = (
        f"h2. Weekly Read-Only Reddit Community & Product-Idea Scan ({week_label})\n"
        "*Cadence & Governance*: Weekly community & product-idea scan pillar under Epic `ATT-2273` "
        "(REQ-PRO-145 / ATT-10061, ATT-10109, `tier-c`, Product Backlog awaiting PO promotion).\n\n"
        "h3. Hard Non-Goals & Strictly Read-Only Boundary\n"
        "* *NEVER post, comment, upvote/downvote, log in, or use Reddit OAuth/bot credentials or interact with Reddit accounts.* "
        "All posting on Reddit remains 100% manual by the human Product Owner.\n"
        "* *NEVER auto-create product backlog tickets* from Reddit threads without explicit PO approval.\n\n"
        "h3. Target Subreddits (Configurable)\n"
        f"{subs_display}\n\n"
        "h3. Credential-Free Read-Only Scan Methodology\n"
        "1. Query public read-only Reddit JSON/RSS feeds (`https://www.reddit.com/r/<sub>/new.json`, "
        "`top.json?t=week`, or `.rss` with a descriptive read-only User-Agent) plus targeted `site:reddit.com` web searches.\n"
        "2. Cover high-value topics: phone-as-bike-computer, ANT+/BLE sensors, Polar H10 / Verity Sense / offline RR / HRV / DFA-a1, "
        "Garmin Varia radar on Android, offline OSM/DEM maps, and open-source / privacy-friendly Strava alternatives.\n"
        "3. Read both post bodies *and* top comments of promising threads (prioritize active threads `< 7 days` old for reply opportunities; "
        "scan up to `14 days` for deeper feature-idea mining).\n"
        "4. Deduplicate against previous `docs/engineering/community/weekly_reddit_*.md` reports so prior threads are not repeated.\n"
        "5. *Codebase-First Gap Check (Mandatory Before Section B)*: Grep and inspect `app/src/main/` before listing any item in Section B. "
        "Fully implemented capabilities MUST move to *Section A* as promotion opportunities instead of being pitched as missing gaps in Section B; "
        "partially implemented capabilities MUST explicitly split *What Already Exists* vs. *What's Missing*.\n\n"
        f"h3. Deliverable (`{report_target}` + Jira Summary Comment)\n"
        f"Write `{report_target}` (including a `| **Date** | {today_str} |` header row) targeting *10–15 high-signal findings*, "
        "and include ALL required per-item fields below in BOTH the markdown report and the Jira summary comment:\n"
        "* *Section A — Helpful-Reply / Promotion Opportunities (5–8 threads)*: Require per-thread "
        "*Subreddit + Title + Date + Direct URL* (plus age & engagement), *Reddit Discussion / Topic* "
        "(concise user problem & comment context), *App Solution / Highlight* "
        "(verified `aTrainingTracker` classes/features in `app/src/main/` and why it fits), and *Draft Reply* "
        "(transparent, non-spammy draft reply for manual PO review/posting) in BOTH the markdown report and the Jira summary comment.\n"
        "* *Section B — Feature / UX Ideas & Competitor Gaps (5–7 threads/themes)*: Require per-idea *Source(s)* "
        "(*Subreddit + Title + Date + Direct URL*) in BOTH the markdown report and the Jira summary comment, alongside recurring pain points, "
        "competitor gaps, and concrete feature/UX hypotheses (strictly proposals for PO review). Apply the *Codebase-First Gap Check* "
        "against `app/src/main/`: move fully implemented capabilities to Section A, and for partially implemented capabilities explicitly "
        "split *What Already Exists* vs. *What's Missing*.\n"
        "Post a structured Jira summary comment containing BOTH Section A (`Subreddit + Title + Date + Direct URL`, "
        "`Reddit Discussion / Topic`, `App Solution / Highlight`, `Draft Reply`) and Section B (`Source(s)` with "
        "`Subreddit + Title + Date + Direct URL`, plus `What Already Exists` vs. `What's Missing` where partially implemented) "
        "before advancing to `Final Review (Human)`.\n"
    )
    new_key = ju.create_issue(
        summary=summary,
        description=desc,
        issuetype_id="Verbesserung",
        parent_key="ATT-2273",
        role=role,
        add_to_sprint=False,
        priority="Medium",
        labels=["process", "community", "reddit-scan", "weekly-reddit-scan", "weekly-review", "tier-c"],
        rank_top=True,
        points=2.0,
        tier="tier-c",
    )
    print(f"Created Weekly Read-Only Reddit Community Scan ticket {new_key} ({week_label}) under ATT-2273 ranked at top of backlog.")
    return new_key


_WEEKLY_PO_SESSION_SUMMARY_RE = re.compile(
    r"^weekly\s+po\s+decision\s+session\b.*\(\d{4}-(?:kw|w)\d{2}\)",
    re.IGNORECASE,
)


def is_weekly_po_session_overdue(sessions_path=None, days_threshold=5, repo_root=None, now=None):
    """
    REQ-PRO-146 / ATT-10137 / ATT-10089:
    Returns True if docs/engineering/reviews/po_sessions.jsonl is missing, empty, contains no
    parseable APPROVED/NOT_PERFORMED session timestamp, or days_threshold (default 5) or more
    days have elapsed since the latest recorded session timestamp.
    """
    if repo_root is None:
        repo_root = os.path.dirname(os.path.dirname(os.path.abspath(_facade_file())))
    if sessions_path is None:
        sessions_path = os.path.join(repo_root, "docs", "engineering", "reviews", "po_sessions.jsonl")

    if not os.path.isfile(sessions_path):
        return True

    latest_dt = None
    try:
        with open(sessions_path, "r", encoding="utf-8", errors="replace") as fh:
            for raw_line in fh:
                line = raw_line.strip()
                if not line:
                    continue
                try:
                    row = json.loads(line)
                except Exception:
                    continue
                if not isinstance(row, dict):
                    continue
                status = str(row.get("status") or "").strip().upper()
                if status not in ("APPROVED", "NOT_PERFORMED"):
                    continue
                dt_utc = ju._parse_jira_timestamp_utc(row.get("recorded_at"))
                if dt_utc is not None and (latest_dt is None or dt_utc > latest_dt):
                    latest_dt = dt_utc
    except Exception:
        return True

    if latest_dt is None:
        return True

    ref_now = now if now is not None else ju.datetime.now(timezone.utc)
    if ref_now.tzinfo is None:
        ref_now = ref_now.replace(tzinfo=timezone.utc)
    else:
        ref_now = ref_now.astimezone(timezone.utc)

    elapsed = (ref_now - latest_dt).days
    return elapsed >= days_threshold


def _parse_iso_week_tuple(text):
    """Parses first 'YYYY-KWww' or 'YYYY-Www' token from text into (year, week) tuple, or None."""
    m = ju._ISO_WEEK_TOKEN_RE.search(str(text or ""))
    if not m:
        return None
    return (int(m.group(1)), int(m.group(2)))


def _extract_sprint_iso_week(sprint_name):
    """Extracts 'YYYY-KWww' strictly from an explicit Schicht date or ISO-week token in sprint_name, or None."""
    s_text = str(sprint_name or "").strip()
    if not s_text:
        return None
    m_date = ju._SCHICHT_DATE_RE.search(s_text)
    if m_date:
        try:
            d = ju.date(int(m_date.group(1)), int(m_date.group(2)), int(m_date.group(3)))
            iso_year, iso_week, _ = d.isocalendar()
            return f"{iso_year}-KW{iso_week:02d}"
        except ValueError as _exc:
            _log_swallowed_exception("weekly_pillars_tail._extract_sprint_iso_week:776", _exc)
    m_week = ju._ISO_WEEK_TOKEN_RE.search(s_text)
    if m_week:
        return f"{int(m_week.group(1))}-KW{int(m_week.group(2)):02d}"
    return None


def _get_active_sprint_iso_weeks(base, role="coordinator"):
    """
    Returns {iso_week_label: [sprint_name, ...]} for all active non-pseudo sprints on the board
    whose name embeds a Schicht date or ISO week, or None if active sprints cannot be queried.
    Guards Monday 00:00-05:00 while Sunday 03_Nacht of the prior ISO week is still active.
    """
    try:
        boards = (ju.jira_request(f"{base}/rest/agile/1.0/board", role=role) or {}).get("values") or []
        if not boards:
            return {}
        board_id = boards[0]["id"]
        sprints = (
            ju.jira_request(f"{base}/rest/agile/1.0/board/{board_id}/sprint?state=active", role=role) or {}
        ).get("values") or []
    except Exception as exc:
        print(f"Warning: Could not inspect active sprints for ISO-week guard: {exc}", file=sys.stderr)
        return None

    active_weeks = {}
    for sp in sprints:
        s_id = sp.get("id")
        s_name = str(sp.get("name") or "").strip()
        if s_id in ju.PROTECTED_PSEUDO_SPRINT_IDS or s_name.lower() in ju.PROTECTED_PSEUDO_SPRINT_NAMES:
            continue
        wk = _extract_sprint_iso_week(s_name)
        if wk:
            active_weeks.setdefault(wk, []).append(s_name)
    return active_weeks


def _issue_in_sprint_id(fields, target_sprint_id):
    """Returns True if issue customfield_10020 contains target_sprint_id."""
    sprints = (fields or {}).get("customfield_10020") or []
    if isinstance(sprints, dict):
        sprints = [sprints]
    for sp in sprints:
        if isinstance(sp, dict):
            try:
                if int(sp.get("id")) == int(target_sprint_id):
                    return True
            except (TypeError, ValueError):
                continue
    return False


def ensure_weekly_po_session_ticket(role="coordinator", force=False, now=None, po_sessions_path=None):
    """
    REQ-PRO-146 / ATT-10137 / ATT-10163 / REQ-PRO-190.2 (ATT-10665):
    Unified Weekly Review, Retro & PO Decision Session routing (replaces separate
    Weekly PO Decision Session ticket creation and floating 5-day weekend trigger):
    - Never creates a second 'Weekly PO Decision Session (<YYYY>-KW<ww>)' ticket.
    - Keeps the active Mon-Sun 'Wochen Review & Retro - <YYYY>-KW<current>' ticket
      in Product Backlog without human-execution throughout its active ISO week.
    - When force=False and ref_date falls inside an active PO_AWAY (PLANNED_ABSENCE) window,
      suppresses automated weekly PO-session routing cleanly so zero duplicate PO-session
      tickets accumulate while finished work continues queuing normally in 453/454.
    - Inspects open 'Wochen Review & Retro - <YYYY>-KW<ww>' tickets under ATT-232
      whose ISO week is strictly prior to the current ISO week (ticket_iso_week < current_iso_week),
      guarded (when force=False) so routing is skipped while any active Jira sprint
      belonging to ticket_iso_week (e.g. Sunday 03_Nacht before Monday 05:00 closeout) is still running.
    - Idempotently ensures the po_weekly_session.py runbook, adds 'weekly-po-session' +
      'human-execution', and routes completed <YYYY>-KW<prev> to 'Bereit für PO Abnahme' (453)
      assigned to 'human' via route_to_po_action_queue (supporting force=True).
    """
    if now is None:
        ref_date = ju.date.today()
    elif isinstance(now, ju.datetime):
        ref_date = now.date()
    else:
        ref_date = now

    if not force:
        try:
            import po_weekly_session as _pws
            eff_sessions = po_sessions_path or _pws.DEFAULT_PO_SESSIONS_PATH
            active_away = _pws.get_active_po_absence(target_date=ref_date, po_sessions_path=eff_sessions)
            if active_away is not None:
                print(
                    f"PO_AWAY active ({active_away['start_date']}..{active_away['end_date']}: "
                    f"{active_away.get('note') or 'PLANNED_ABSENCE'}): suppressing weekly PO session routing until PO return."
                )
                return None
        except Exception as _exc:
            _log_swallowed_exception("weekly_pillars_tail.ensure_weekly_po_session_ticket:po_away", _exc)

    cur_y, cur_w, _ = ref_date.isocalendar()
    current_week_tuple = (cur_y, cur_w)
    current_week_label = f"{cur_y}-KW{cur_w:02d}"

    config = ju.get_config(role=role)
    base = (config.get("JIRA_URL") or "").rstrip("/")
    jql = (
        'project = ATT AND parent = ATT-232 AND status != "Erledigt" '
        'AND summary ~ "Wochen Review" ORDER BY created DESC'
    )
    open_weekly = ju.paged_jql_search(
        jql,
        ["summary", "status", "labels", "assignee", "description", "customfield_10020"],
        role=role,
        config=config,
    ) or []

    parsed_weekly = []
    for issue in open_weekly:
        fields = issue.get("fields", {}) or {}
        summary = str(fields.get("summary") or "").strip()
        if not (ju._WEEKLY_RETRO_SUMMARY_PREFIX_RE.search(summary) or ju.is_weekly_retro_ticket(issue)):
            continue
        wk_tuple = _parse_iso_week_tuple(summary)
        if wk_tuple is None:
            continue
        wk_label = f"{wk_tuple[0]}-KW{wk_tuple[1]:02d}"
        parsed_weekly.append((wk_tuple, wk_label, issue))

    parsed_weekly.sort(key=lambda item: item[0], reverse=True)
    prior_candidates = [item for item in parsed_weekly if item[0] < current_week_tuple]

    if prior_candidates:
        candidates = prior_candidates
    elif force and parsed_weekly:
        candidates = [parsed_weekly[0]]
    else:
        print(
            f"No completed prior-week Wochen Review & Retro ticket pending PO routing "
            f"(active week: {current_week_label})."
        )
        return None

    active_sprint_weeks = None
    if not force:
        active_sprint_weeks = _get_active_sprint_iso_weeks(base, role=role)

    human_account_id = ju.ROLE_ACCOUNT_IDS["human"]
    routed_keys = []
    for _wk_tuple, wk_label, issue in candidates:
        issue_key = issue["key"]
        fields = issue.get("fields", {}) or {}
        labels_lower = {str(lbl).strip().lower() for lbl in (fields.get("labels") or [])}
        in_453 = _issue_in_sprint_id(fields, ju.PO_REVIEW_QUEUE_SPRINT_ID)
        assignee_id = str(((fields.get("assignee") or {}).get("accountId")) or "").strip()
        is_human = assignee_id == human_account_id
        has_po_lbl = "weekly-po-session" in labels_lower
        has_human_lbl = "human-execution" in labels_lower
        desc_raw = fields.get("description")
        desc_text = "\n".join(ju._extract_description_lines_for_dependencies(desc_raw))
        has_runbook = "po_weekly_session.py" in desc_text and "record-session" in desc_text

        needs_routing = not (in_453 and is_human and has_po_lbl and has_human_lbl and has_runbook)
        if not force and needs_routing:
            if active_sprint_weeks is None:
                print(
                    f"Skipping routing for {issue_key} ({wk_label}): unable to verify active sprint state."
                )
                continue
            if wk_label in active_sprint_weeks:
                running = ", ".join(active_sprint_weeks[wk_label])
                print(
                    f"Skipping routing for {issue_key} ({wk_label}): active sprint '{running}' still running."
                )
                continue

        if not has_runbook:
            runbook = ju._build_weekly_po_session_runbook(wk_label)
            if isinstance(desc_raw, str) and desc_raw.strip():
                updated_desc = f"{desc_raw.rstrip()}\n\n{runbook}"
            elif desc_text.strip():
                updated_desc = f"{desc_text.strip()}\n\n{runbook}"
            else:
                updated_desc = runbook
            ju.update_issue_description(issue_key, updated_desc, role=role)

        if not has_po_lbl:
            ju.add_label(issue_key, ["weekly-po-session"], role=role)

        if not (in_453 and is_human and has_human_lbl):
            ju.route_to_po_action_queue(issue_key, role=role)
            print(
                f"Routed completed Wochen Review & Retro {issue_key} ({wk_label}) "
                f"to '{ju.PO_REVIEW_QUEUE_NAME}' (ID {ju.PO_REVIEW_QUEUE_SPRINT_ID}) assigned to human."
            )
        else:
            print(
                f"Completed Wochen Review & Retro {issue_key} ({wk_label}) already routed "
                f"to '{ju.PO_REVIEW_QUEUE_NAME}' (ID {ju.PO_REVIEW_QUEUE_SPRINT_ID})."
            )
        routed_keys.append(issue_key)

    return routed_keys[0] if routed_keys else None


def ensure_weekly_release_dossier_refresh_ticket(
    role="coordinator",
    force=False,
    repo_root=None,
    max_age_days=7.0,
    now=None,
    freshness_checker=None,
):
    """
    REQ-PRO-200.3 (ATT-11011): Scans unreleased docs/releases/V* dossiers via the shared
    stdlib freshness evaluator. Returns None (0 Jira calls) when no unreleased dossier is
    stale (unless force=True); otherwise deduplicates or creates 1 Verbesserung refresh
    ticket under ATT-232 with stale artifact diagnostics and refresh runbook.
    """
    eff_root = os.path.abspath(repo_root) if repo_root else os.path.dirname(os.path.dirname(os.path.abspath(_facade_file())))
    if freshness_checker is not None:
        report = dict(freshness_checker(eff_root, max_age_days, now) or {})
    else:
        try:
            import verify_requirement_governance as _vrg
        except ImportError:
            from tools import verify_requirement_governance as _vrg
        report = _vrg.check_release_dossier_freshness(
            repo_root=eff_root, max_age_days=max_age_days, now=now, include_released=False
        )

    stale_dossiers = [d for d in (report.get("dossiers") or []) if d.get("stale")]
    if not stale_dossiers and not force:
        print("Release dossier freshness check: 0 stale unreleased release dossier(s).")
        return None

    target_tags = [str(d["release_tag"]) for d in stale_dossiers] if stale_dossiers else ["active"]
    tag_label = ", ".join(target_tags)
    config = ju.get_config(role=role)
    jql = (
        'project = ATT AND parent = ATT-232 AND status != "Erledigt" '
        'AND (labels = "release-dossier-refresh" OR summary ~ "Refresh stale release dossier") '
        'ORDER BY created DESC'
    )
    existing = ju.paged_jql_search(jql, ["summary", "status", "labels"], role=role, config=config) or []
    for issue in existing:
        fields = issue.get("fields", {}) or {}
        summary = str(fields.get("summary") or "")
        labels = {str(lbl).lower() for lbl in (fields.get("labels") or [])}
        if "release-dossier-refresh" in labels or "refresh stale release dossier" in summary.lower():
            status = (fields.get("status") or {}).get("name", "Unknown")
            print(f"Release dossier refresh ticket already exists: {issue['key']} — {summary} [{status}]")
            return issue["key"]

    iso_year, iso_week, _ = ju.datetime.now().isocalendar()
    week_label = f"{iso_year}-KW{iso_week:02d}"
    detail_lines = [
        f"* `{d['dossier_rel']}/`: {'; '.join(d.get('stale_reasons') or ['stale'])}"
        for d in stale_dossiers
    ] or ["* Forced release dossier refresh requested (`--force`)."]
    primary_tag = target_tags[0]
    summary = f"Refresh stale release dossier: {tag_label} ({week_label})"
    desc = (
        f"h2. Stale Unreleased Release Dossier Detected ({week_label} — ATT-11011)\n"
        f"Target Ref: `{report.get('target_ref', 'develop')}` (`{report.get('target_short_sha') or 'N/A'}`) | "
        f"Freshness Threshold: `<= {report.get('max_age_days', max_age_days):g} days`\n\n"
        + "\n".join(detail_lines)
        + "\n\nh3. Refresh Runbook\n"
        f"1. Re-run real APK SYS.4 integration on emulator (`python3 device_testing/run_sys4_apk_integration.py --release-copy docs/releases/{primary_tag}/system_integration_results.json`).\n"
        f"2. Regenerate `verification_summary.md` (`python3 tools/generate_release_verification_summary.py --tag {primary_tag}`).\n"
        f"3. Refresh SPL.2 preview (`python3 tools/baseline_manager.py prepare-release-approval --release {primary_tag} --target-ref develop --out docs/releases/{primary_tag}/management_release_approval.md`).\n"
    )
    new_key = ju.create_issue(
        summary=summary, description=desc, issuetype_id="Verbesserung", parent_key="ATT-232",
        role=role, add_to_sprint=False, priority="Medium",
        labels=["process", "release", "release-dossier-refresh", "weekly-review", "tier-b"],
        rank_top=True, points=2.0, tier="tier-b",
    )
    print(f"Created release dossier refresh ticket {new_key} for {tag_label} ({week_label}).")
    return new_key


def ensure_weekly_reviews(role="coordinator", force=False, claude_completion=None):
    """Coordinates all weekly governance, verification, Open Testing, community scan, PO decision session & release dossier freshness pillars (REQ-PRO-095/096/135/136/144/145/146/200)."""
    code_review_kwargs = {"role": role, "force": force}
    if claude_completion is not None:
        code_review_kwargs["claude_completion"] = claude_completion
    return {
        "code_review": ju.ensure_weekly_review_ticket(**code_review_kwargs),
        "aspice_audit": ju.ensure_weekly_aspice_audit_ticket(role=role, force=force),
        "emulator_sweep": ju.ensure_weekly_emulator_sweep_ticket(role=role, force=force),
        "full_test_suite": ju.ensure_weekly_full_test_suite_ticket(role=role, force=force),
        "qa_sample": ju.ensure_weekly_qa_sample_ticket(role=role, force=force),
        "play_store_beta": ju.ensure_weekly_play_store_beta_ticket(role=role, force=force),
        "reddit_scan": ju.ensure_weekly_reddit_scan_ticket(role=role, force=force),
        "po_session": ju.ensure_weekly_po_session_ticket(role=role, force=force),
        "release_dossier_refresh": ju.ensure_weekly_release_dossier_refresh_ticket(role=role, force=force),
    }


def _fetch_po_review_followup_types(role="coordinator"):
    """Fetches {issue_key: issuetype_name} for all PO review follow-up tickets (label po-review-followup)."""
    try:
        followups = ju.paged_jql_search(
            "project = ATT AND labels = po-review-followup",
            ["issuetype"],
            role=role,
        )
        return {
            i["key"]: ((i.get("fields") or {}).get("issuetype") or {}).get("name", "")
            for i in followups
            if i.get("key")
        }
    except (Exception, SystemExit):
        return {}


DEFAULT_JIRA_URL = "https://atrainingtracker.atlassian.net"
