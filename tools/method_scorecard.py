#!/usr/bin/env python3
"""
Weekly Method Scorecard for Lean AAA v2 (ATT-9539, Parent Epic ATT-9537).

Computes ISO-week product-vs-process effort split, defects per practice,
risk-tier ticket/SP breakdown, cost per ticket, and measured human PO minutes,
compares every metric against docs/engineering/metrics/baseline_2026-KW47.json,
persists idempotently to docs/engineering/metrics/method_scorecard.jsonl,
and optionally posts a compact scorecard to the rolling Wochen Review & Retro ticket.
"""

import argparse
import datetime as dt
import json
import math
import os
import re
import subprocess
import sys
from collections import Counter
from zoneinfo import ZoneInfo

_BERLIN_TZ = ZoneInfo("Europe/Berlin")
_TOOLS_DIR = os.path.dirname(os.path.abspath(__file__))
if _TOOLS_DIR not in sys.path:
    sys.path.insert(0, _TOOLS_DIR)

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
DEFAULT_BASELINE_PATH = os.path.join(REPO_ROOT, "docs", "engineering", "metrics", "baseline_2026-KW47.json")
DEFAULT_PROCESS_METRICS_PATH = os.path.join(REPO_ROOT, "docs", "engineering", "metrics", "process_metrics.jsonl")
DEFAULT_SCORECARD_JSONL = os.path.join(REPO_ROOT, "docs", "engineering", "metrics", "method_scorecard.jsonl")
DEFAULT_FLAKE_REGISTER_JSONL = os.path.join(REPO_ROOT, "docs", "engineering", "metrics", "flake_register.jsonl")
DEFAULT_PO_SESSIONS_JSONL = os.path.join(REPO_ROOT, "docs", "engineering", "reviews", "po_sessions.jsonl")
DEFAULT_V5_BURNUP_PNG = os.path.join(REPO_ROOT, "docs", "management", "v5_0_0_roadmap_burnup.png")
DEFAULT_TST_RATCHET_JSON = os.path.join(REPO_ROOT, "tools", "verified_tst_ratchet_baseline.json")

WEEKLY_VERDICT_PASS = "PASS"
WEEKLY_VERDICT_PASS_RECONCILED = "PASS (reconciled)"
WEEKLY_VERDICT_FAIL = "FAIL"
WEEKLY_VERDICT_UNKNOWN = "UNKNOWN"
VALID_WEEKLY_VERDICTS = frozenset({
    WEEKLY_VERDICT_PASS,
    WEEKLY_VERDICT_PASS_RECONCILED,
    WEEKLY_VERDICT_FAIL,
    WEEKLY_VERDICT_UNKNOWN,
})
DEFAULT_POST_HOC_REREVIEW_QUEUE_PATH = os.path.join(
    REPO_ROOT, "docs", "engineering", "qa_audits", "post_hoc_claude_rereview_queue.md"
)
DEFAULT_V5_TARGET_RELEASE_DATE = "2026-12-28"
ADVISORY_COMMIT_PROD_MIN_PERCENT = 65.0
ADVISORY_GATE3_MAX_REVISION_RATE_PERCENT = 35.0

PO_APPROVED_SPRINT_ID = 447
PO_ACCEPTANCE_SPRINT_ID = 453
PO_SYSTEMTEST_SPRINT_ID = 454

ISO_WEEK_RE = re.compile(r"^(\d{4})-(?:KW|W)(\d{2})$", re.IGNORECASE)
SPRINT_DATE_RE = re.compile(r"^(\d{4}-\d{2}-\d{2})")
STAGE6_PROVENANCE_RE = re.compile(r"\[STAGE6-PROVENANCE\s+([^\]]+)\]")
RELEASE_MARKER_RE = re.compile(r"^\s*--\s*Release\s+V?([0-9]+(?:\.[0-9]+)*)\s*--\s*$", re.IGNORECASE)
SEPARATOR_MARKER_RE = re.compile(r"^\s*--\s*.+\s*--\s*$")
REGRESSION_FROM_ATT_RE = re.compile(
    r"\bregression\s+(?:from|of|in|introduced\s+by)\s+`?(ATT-\d+)`?",
    re.IGNORECASE,
)
V5_MILESTONES = (
    {"id": "M1", "label": "M1: Big Feature Freeze", "kind": "milestone", "start": "2026-11-29", "end": "2026-11-29", "note": "Nov 29 · Frozen", "color": "#10B981"},
    {"id": "M2", "label": "M2: Stabilization & Audit Fixes", "kind": "phase", "start": "2026-11-30", "end": "2026-12-13", "note": "KW49–KW50 (2w)", "color": "#2563EB"},
    {"id": "M3", "label": "M3: Beta Cut (5.0.0-beta.2026-12-13)", "kind": "milestone", "start": "2026-12-13", "end": "2026-12-13", "note": "Dec 13 · Beta Cut", "color": "#D97706"},
    {"id": "M4", "label": "M4: Pixel 10 SYS.5 Field Testing", "kind": "phase", "start": "2026-12-14", "end": "2026-12-27", "note": "KW51–KW52 (SYS-VRF-001..008)", "color": "#7C3AED"},
    {"id": "M5", "label": "M5: Target V5.0.0 Release", "kind": "milestone", "start": "2026-12-28", "end": "2026-12-28", "note": "Dec 28 · Target GA", "color": "#059669"},
)
ALLOWED_STAGE6_FALLBACK_REASONS = ("claude_quota_exhausted", "anthropic_upstream_outage")


def _load_known_stage6_plan_model_vendors():
    """Import single-source KNOWN_STAGE6_PLAN_MODEL_VENDORS from jira_util across both import paths (REQ-PRO-181.4)."""
    for mod_name in ("jira_util", "tools.jira_util"):
        existing = sys.modules.get(mod_name)
        if existing is not None and hasattr(existing, "KNOWN_STAGE6_PLAN_MODEL_VENDORS"):
            return existing.KNOWN_STAGE6_PLAN_MODEL_VENDORS
    try:
        if __package__:
            from . import jira_util as _ju
        else:
            import jira_util as _ju
        return _ju.KNOWN_STAGE6_PLAN_MODEL_VENDORS
    except Exception:
        return {
            "MODEL_PLACEHOLDER_M402": "anthropic",
            "MODEL_PLACEHOLDER_M405": "anthropic",
            "MODEL_PLACEHOLDER_M532": "google",
            "MODEL_PLACEHOLDER_M530": "google",
            "MODEL_PLACEHOLDER_M562": "google",
        }


KNOWN_STAGE6_PLAN_MODEL_VENDORS = _load_known_stage6_plan_model_vendors()
POST_HOC_QUEUE_ROW_RE = re.compile(
    r"^\|\s*(P[0-9]+)\s*\|\s*`?(ATT-\d+)`?\s*\|.*\|\s*`?(PENDING|IN_PROGRESS|COMPLETED|DONE|WAIVED)`?\s*\|",
    re.IGNORECASE,
)

PATH_CLASSES = (
    "production_code",
    "tests",
    "per_ticket_docs",
    "living_specs",
    "process_tooling_and_other_docs",
)
MACHINE_EVIDENCE_CLASS = "machine_evidence_bundles"


def parse_iso_week(week_str):
    """Parse 'YYYY-KWnn' or 'YYYY-Wnn' into (iso_week_label, start_date, end_date)."""
    m = ISO_WEEK_RE.match(week_str.strip())
    if not m:
        raise ValueError(f"Invalid ISO week '{week_str}'. Expected format YYYY-KWnn (e.g. 2026-KW47).")
    year, week = int(m.group(1)), int(m.group(2))
    start_date = dt.date.fromisocalendar(year, week, 1)
    end_date = dt.date.fromisocalendar(year, week, 7)
    return f"{year}-KW{week:02d}", start_date, end_date


def current_iso_week(today=None):
    today = today or dt.date.today()
    iso = today.isocalendar()
    return f"{iso.year}-KW{iso.week:02d}"


def classify_path(path):
    """Classify a repo-relative path into the 5 H1 protocol path classes or machine_evidence_bundles."""
    p = path.lstrip("./")
    if p.startswith("app/src/main/"):
        return "production_code"
    if p.startswith("app/src/test/") or p.startswith("app/src/androidTest/"):
        return "tests"
    if p.startswith("docs/engineering/test_evidence/tickets/"):
        return MACHINE_EVIDENCE_CLASS
    if p.startswith((
        "docs/engineering/analysis/",
        "docs/engineering/test_specs/",
        "docs/engineering/plans/",
        "docs/engineering/walkthroughs/",
        "docs/engineering/tickets/",
    )):
        return "per_ticket_docs"
    if (
        p.startswith(("docs/requirements/", "docs/tests/", "docs/system/", "docs/architecture"))
        or p in ("docs/requirements.md", "docs/tests.md")
    ):
        return "living_specs"
    return "process_tooling_and_other_docs"


def parse_git_numstat_output(output):
    """
    Parse `git log --no-merges --numstat --format=COMMIT:%H` output into effort & commit stats.
    Machine evidence bundles (docs/engineering/test_evidence/tickets/**) are tracked separately
    and excluded from the H1 authored/code/tooling denominator (ATT-9896).
    """
    lines_added = Counter({cls: 0 for cls in PATH_CLASSES})
    lines_deleted = Counter({cls: 0 for cls in PATH_CLASSES})
    ev_added = 0
    ev_deleted = 0
    total_commits = 0
    commits_touching_prod = 0
    cur_has_prod = False
    in_commit = False

    for line in output.splitlines():
        if line.startswith("COMMIT:"):
            if in_commit:
                total_commits += 1
                if cur_has_prod:
                    commits_touching_prod += 1
            in_commit = True
            cur_has_prod = False
        elif "\t" in line:
            parts = line.split("\t", 2)
            if len(parts) == 3:
                added_s, deleted_s, rel_path = parts
                if added_s.isdigit() and deleted_s.isdigit():
                    cls = classify_path(rel_path)
                    added_i = int(added_s)
                    deleted_i = int(deleted_s)
                    if cls == MACHINE_EVIDENCE_CLASS:
                        ev_added += added_i
                        ev_deleted += deleted_i
                    else:
                        lines_added[cls] += added_i
                        lines_deleted[cls] += deleted_i
                        if cls == "production_code":
                            cur_has_prod = True
    if in_commit:
        total_commits += 1
        if cur_has_prod:
            commits_touching_prod += 1

    total_added = sum(lines_added.values())
    all_added = total_added + ev_added
    classes = {}
    for cls in PATH_CLASSES:
        added = lines_added[cls]
        pct = round(100.0 * added / total_added, 1) if total_added > 0 else 0.0
        classes[cls] = {"lines_added": added, "lines_deleted": lines_deleted[cls], "share_percent": pct}

    ev_share = round(100.0 * ev_added / all_added, 1) if all_added > 0 else 0.0
    no_prod = total_commits - commits_touching_prod
    prod_commit_pct = round(100.0 * commits_touching_prod / total_commits, 1) if total_commits > 0 else 0.0
    return {
        "effort_split": {
            "total_lines_added": total_added,
            "total_lines_added_including_machine_evidence": all_added,
            "classes": classes,
            "machine_evidence_bundles": {
                "lines_added": ev_added,
                "lines_deleted": ev_deleted,
                "share_of_all_lines_added_percent": ev_share,
            },
        },
        "commits": {
            "total_non_merge_commits": total_commits,
            "commits_touching_production_code": commits_touching_prod,
            "commits_touching_production_code_percent": prod_commit_pct,
            "commits_without_production_code": no_prod,
            "commits_without_production_code_percent": round(100.0 - prod_commit_pct, 1) if total_commits > 0 else 0.0,
        },
    }


def resolve_git_commit_sha(repo_root, ref):
    """
    Resolve a symbolic git ref (e.g. 'HEAD', 'develop') to its exact 40-char commit SHA.
    Falls back to the input ref when repo_root is not a git repository (ATT-10128 / C49-08).
    """
    if not repo_root or not ref:
        return ref
    ref_s = str(ref).strip()
    if re.fullmatch(r"[0-9a-fA-F]{40}", ref_s):
        return ref_s.lower()
    try:
        out = subprocess.check_output(
            ["git", "-C", repo_root, "rev-parse", "--verify", f"{ref_s}^{{commit}}"],
            stderr=subprocess.DEVNULL,
            text=True,
            timeout=30,
        ).strip()
        if out:
            return out
    except Exception:
        pass
    return ref


def collect_git_metrics(repo_root, ref, start_date, end_date):
    since_arg = dt.datetime.combine(start_date, dt.time.min, tzinfo=_BERLIN_TZ).isoformat()
    until_arg = dt.datetime.combine(end_date, dt.time(23, 59, 59), tzinfo=_BERLIN_TZ).isoformat()
    cmd = [
        "git", "-C", repo_root, "log", ref,
        f"--since={since_arg}", f"--until={until_arg}",
        "--no-merges", "--numstat", "--format=COMMIT:%H",
    ]
    out = subprocess.check_output(cmd, text=True, errors="replace", timeout=60)
    return parse_git_numstat_output(out)


def aggregate_process_metrics(jsonl_path, start_date, end_date, process_version=None, cache_path=None):
    """Aggregate Schicht records from process_metrics.jsonl (plus non-duplicate post-ATT-10664 cache rows) in [start_date, end_date]."""
    records = []
    seen_sprint_names = set()
    if os.path.isfile(jsonl_path):
        with open(jsonl_path, "r", encoding="utf-8") as f:
            for lineno, line in enumerate(f, 1):
                line = line.strip()
                if not line:
                    continue
                try:
                    rec = json.loads(line)
                except json.JSONDecodeError as exc:
                    print(
                        f"Warning: Skipping malformed JSONL line {lineno} in {jsonl_path} ({exc}).",
                        file=sys.stderr,
                    )
                    continue
                if process_version and rec.get("process_version") != process_version:
                    continue
                m = SPRINT_DATE_RE.match(str(rec.get("sprint_name", "")))
                if not m:
                    continue
                rec_date = dt.date.fromisoformat(m.group(1))
                if start_date <= rec_date <= end_date:
                    records.append(rec)
                    seen_sprint_names.add(str(rec.get("sprint_name") or "").strip().lower())

    eff_cache_path = None
    if cache_path and str(cache_path).strip():
        eff_cache_path = os.path.expanduser(str(cache_path).strip())
    else:
        env_cache = (os.environ.get("ATT_SCHICHT_METRICS_CACHE") or "").strip()
        if env_cache:
            eff_cache_path = os.path.expanduser(env_cache)
        elif jsonl_path and os.path.realpath(jsonl_path) == os.path.realpath(DEFAULT_PROCESS_METRICS_PATH):
            try:
                import sprint_metrics as _sm
                eff_cache_path = _sm.get_default_schicht_metrics_cache_path()
            except Exception:
                eff_cache_path = None

    cache_merged_schichten = 0
    if eff_cache_path and os.path.isfile(eff_cache_path):
        with open(eff_cache_path, "r", encoding="utf-8") as cf:
            for lineno, line in enumerate(cf, 1):
                line = line.strip()
                if not line:
                    continue
                try:
                    rec = json.loads(line)
                except json.JSONDecodeError as exc:
                    print(
                        f"Warning: Skipping malformed JSONL line {lineno} in {eff_cache_path} ({exc}).",
                        file=sys.stderr,
                    )
                    continue
                if process_version and rec.get("process_version") != process_version:
                    continue
                sname_raw = str(rec.get("sprint_name") or "").strip()
                sname_key = sname_raw.lower()
                if not sname_key or sname_key in seen_sprint_names:
                    continue
                m = SPRINT_DATE_RE.match(sname_raw)
                if not m:
                    continue
                rec_date = dt.date.fromisoformat(m.group(1))
                if start_date <= rec_date <= end_date:
                    records.append(rec)
                    seen_sprint_names.add(sname_key)
                    cache_merged_schichten += 1

    g15_total = 0
    g15_rev = 0
    per_gate = {}
    g6_eval = 0
    g6_bounced_tickets = 0
    g6_bounces = 0
    completed_tickets = 0
    completed_sp = 0.0
    wall_hours = 0.0
    tb_evaluated = 0
    tb_within = 0
    tb_deviations = 0
    tb_max_overrun = None
    tb_deviation_schichten = []

    for rec in records:
        sname = str(rec.get("sprint_name", ""))
        if "01_Früh" in sname or "01_Frueh" in sname:
            wall_hours += 10.0
        elif "02_Spät" in sname or "02_Spaet" in sname or "03_Nacht" in sname:
            wall_hours += 7.0

        tp = rec.get("throughput") or {}
        completed_tickets += int(tp.get("completed_tickets", 0) or 0)
        completed_sp += float(tp.get("completed_story_points", 0.0) or 0.0)

        tb = rec.get("schedule_timebox")
        if isinstance(tb, dict) and tb.get("status"):
            tb_evaluated += 1
            if tb.get("is_overrun") or str(tb.get("status")).upper() == "DEVIATION":
                tb_deviations += 1
                if sname:
                    tb_deviation_schichten.append(sname)
            else:
                tb_within += 1
            ovr = tb.get("overrun_minutes")
            if isinstance(ovr, (int, float)) and (tb_max_overrun is None or float(ovr) > tb_max_overrun):
                tb_max_overrun = round(float(ovr), 1)

        gates = (rec.get("quality_gates") or {}).get("gates") or {}
        for gk in ("gate_1", "gate_2", "gate_3", "gate_4", "gate_5"):
            g = gates.get(gk) or {}
            tot = int(g.get("total_subtasks", 0) or 0)
            rev = int(g.get("revisions", 0) or 0)
            g15_total += tot
            g15_rev += rev
            entry = per_gate.setdefault(gk, {"total_subtasks": 0, "revisions": 0})
            entry["total_subtasks"] += tot
            entry["revisions"] += rev

        g6 = gates.get("gate_6") or {}
        g6_eval += int(g6.get("total_tickets", g6.get("total_subtasks", 0)) or 0)
        g6_bounced_tickets += int(g6.get("revisions", 0) or 0)
        g6_bounces += int(g6.get("bounces", 0) or 0)

    active_gates = [
        gk for gk in ("gate_1", "gate_2", "gate_3", "gate_4", "gate_5")
        if (per_gate.get(gk) or {}).get("total_subtasks", 0) > 0
    ]
    gate_3_only = (
        (per_gate.get("gate_3") or {}).get("total_subtasks", 0) > 0
        and all((per_gate.get(gk) or {}).get("total_subtasks", 0) == 0 for gk in ("gate_1", "gate_2", "gate_4", "gate_5"))
    )

    return {
        "schichten_completed": len(records),
        "cache_merged_schichten": cache_merged_schichten,
        "timebox_summary": {
            "standard": "MAN.3.BP8",
            "evaluated_schichten": tb_evaluated,
            "within_timebox": tb_within,
            "deviations": tb_deviations,
            "max_overrun_minutes": tb_max_overrun,
            "deviation_schichten": sorted(tb_deviation_schichten),
        },
        "gates_1_to_5": {
            "total_subtasks_evaluated": g15_total,
            "revisions": g15_rev,
            "revision_rate_percent": round(100.0 * g15_rev / g15_total, 2) if g15_total > 0 else 0.0,
            "per_gate": per_gate,
            "active_gates": active_gates,
            "gate_3_only": gate_3_only,
        },
        "stage_6_cold_review": {
            "tickets_evaluated": g6_eval,
            "tickets_bounced": g6_bounced_tickets,
            "ticket_bounce_rate_percent": round(100.0 * g6_bounced_tickets / g6_eval, 1) if g6_eval > 0 else 0.0,
            "total_bounces": g6_bounces,
        },
        "throughput": {
            "completed_tickets": completed_tickets,
            "completed_story_points": round(completed_sp, 1),
            "mean_sp_per_ticket": round(completed_sp / completed_tickets, 2) if completed_tickets > 0 else 0.0,
            "estimated_schicht_wall_hours_total": round(wall_hours, 1),
            "mean_wall_minutes_per_ticket": round(60.0 * wall_hours / completed_tickets, 1) if completed_tickets > 0 else 0.0,
        },
    }


def read_po_minutes(po_sessions_path, iso_week):
    """Read measured PO session minutes for iso_week strictly from the latest APPROVED row in po_sessions.jsonl; returns None otherwise."""
    if not os.path.isfile(po_sessions_path):
        return None
    target_week = str(iso_week or "").strip()
    if not target_week:
        return None
    latest_row = None
    with open(po_sessions_path, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            rec = json.loads(line)
            if isinstance(rec, dict) and str(rec.get("iso_week") or "").strip() == target_week:
                latest_row = rec
    if latest_row is None or str(latest_row.get("status") or "").strip().upper() != "APPROVED":
        return None
    if latest_row.get("minutes") is None:
        return None
    try:
        mins = float(latest_row["minutes"])
    except (TypeError, ValueError):
        return None
    if not math.isfinite(mins) or mins <= 0:
        return None
    return round(mins, 1)


def read_po_session_status_and_deviations(
    po_sessions_path,
    iso_week,
    reviews_dir=None,
    today=None,
    async_active_weeks=None,
):
    """
    Inspect po_sessions.jsonl and companion po_deviation_*.md / missing prior weeks for
    iso_week's session status and open deviations via shared po_weekly_session logic
    (ATT-9516 / AC 3, refined by ATT-10665 / REQ-PRO-190: APPROVED > ASYNC_ACTIVE > PLANNED_ABSENCE > NOT_PERFORMED).
    """
    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import po_weekly_session

    rows = po_weekly_session.load_po_sessions(po_sessions_path) if po_sessions_path else []
    raw_status = None
    for rec in rows:
        if rec.get("iso_week") == iso_week:
            st = str(rec.get("status") or "").strip().upper()
            raw_status = st or None
    async_set = {str(w).strip() for w in (async_active_weeks or ()) if str(w).strip()}
    absence = (
        po_weekly_session.get_po_absence_for_iso_week(iso_week, po_sessions_path=po_sessions_path)
        if po_sessions_path and iso_week
        else None
    )
    if raw_status == "APPROVED":
        week_status = "APPROVED"
    elif raw_status == "ASYNC_ACTIVE" or iso_week in async_set:
        week_status = "ASYNC_ACTIVE"
    elif raw_status == "PLANNED_ABSENCE" or absence is not None:
        week_status = "PLANNED_ABSENCE"
    else:
        week_status = raw_status

    effective_reviews_dir = (
        reviews_dir if reviews_dir is not None else (os.path.dirname(po_sessions_path) if po_sessions_path else None)
    )
    open_devs = po_weekly_session.collect_open_review_deviations(
        po_sessions_path=po_sessions_path,
        reviews_dir=effective_reviews_dir,
        today=today,
        async_active_weeks=async_set or None,
    )
    return week_status, open_devs


def classify_po_acceptance_buckets(accepted_issues, followup_issue_types_by_key=None):
    """
    Delegate to sprint_metrics.classify_po_acceptance_buckets so weekly scorecard and per-Schicht
    metrics use identical 3-way follow-up bucketing (clean / refinement / bug_escape, recognizing
    dedicated 'Follow-up' links + legacy 'Relates' + 'po-review-followup' while ignoring 'Beifang'
    / 'review-beifang') AND persisted '[PO Review Comment]' coverage tracking.
    """
    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import sprint_metrics

    return sprint_metrics.classify_po_acceptance_buckets(
        accepted_issues,
        followup_issue_types_by_key=followup_issue_types_by_key,
    )


def _extract_comment_text(body):
    """Extract plain text from either a Jira v2 comment string or a Jira v3 ADF body."""
    if isinstance(body, str):
        return body
    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import sprint_metrics

    return sprint_metrics.extract_text_from_comment_body(body)


def parse_stage6_provenance_from_comments(comments):
    """
    Parse [STAGE6-PROVENANCE key=value ...] tags from Jira issue comments (ATT-9546, ATT-9902, ATT-10502).
    Delegates to jira_util.parse_stage6_provenance_from_comments() for ADF-safe key-boundary parsing.
    """
    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import jira_util

    return jira_util.parse_stage6_provenance_from_comments(comments)


def _is_valid_circuit_breaker_probe_reuse(occurrences, jira_util_mod, window_minutes=60):
    """
    Evaluate whether cross-ticket citations of a probe ID all fall within a valid
    <= window_minutes (60-min) same-window Schicht circuit-breaker (ATT-10563).
    Returns True strictly when:
      1. All occurrences are `anthropic_upstream_outage` fallbacks,
      2. At least one occurrence carries explicit circuit-breaker/timestamp provenance
         (`probe_ts=...` or `circuit_breaker=...`), preventing historical KW49/KW50
         untagged probe reuse from being excused, and
      3. Every cross-ticket citation has a verifiable timestamp within `<= window_minutes`
         of the earliest probe/comment timestamp (`origin_dt`).
    """
    if not occurrences:
        return False
    max_window_sec = float(window_minutes) * 60.0
    parsed = []
    has_cb_provenance = False
    for issue_key, row_prov in occurrences:
        row_fb = (row_prov.get("fallback") or "none").strip().lower()
        if row_fb != "anthropic_upstream_outage":
            return False
        probe_dt = jira_util_mod._parse_jira_timestamp_utc(row_prov.get("probe_ts"))
        comment_dt = jira_util_mod._parse_jira_timestamp_utc(row_prov.get("comment_created"))
        cb_raw = str(row_prov.get("circuit_breaker") or "").strip().lower()
        cb_active = cb_raw not in ("", "false", "0", "none")
        if probe_dt is not None or cb_active:
            has_cb_provenance = True
        parsed.append({
            "issue_key": issue_key,
            "probe_dt": probe_dt,
            "comment_dt": comment_dt,
            "cb_active": cb_active,
        })

    if not has_cb_provenance:
        return False

    all_dts = [d for item in parsed for d in (item["probe_dt"], item["comment_dt"]) if d is not None]
    if not all_dts:
        return False
    origin_dt = min(all_dts)

    origin_ticket_keys = set()
    for item in parsed:
        if item["cb_active"]:
            continue
        verdict_dt = item["comment_dt"] or item["probe_dt"]
        if verdict_dt is not None and abs((verdict_dt - origin_dt).total_seconds()) <= 300:
            origin_ticket_keys.add(item["issue_key"])

    for item in parsed:
        is_origin_ticket = (not item["cb_active"]) and (item["issue_key"] in origin_ticket_keys)
        if is_origin_ticket:
            verdict_dt = item["comment_dt"] or item["probe_dt"]
            if verdict_dt is None:
                return False
            delta_sec = (verdict_dt - origin_dt).total_seconds()
            if delta_sec < -300 or delta_sec > max_window_sec:
                return False
        else:
            if item["comment_dt"] is None:
                return False
            if not (item["cb_active"] or item["probe_dt"] is not None):
                return False
            delta_sec = (item["comment_dt"] - origin_dt).total_seconds()
            if delta_sec < -300 or delta_sec > max_window_sec:
                return False
            if item["probe_dt"] is not None and (item["probe_dt"] - origin_dt).total_seconds() < -300:
                return False
    return True


def _verify_stage6_outage_probes(prov, jira_util_mod, resolver_fn, cache):
    """Verify Sonnet (M405) + Opus (M402) outage probes via cached agentapi metadata; distinguish legacy rows."""
    sonnet_id = (prov.get("sonnet_probe_conv_id") or prov.get("probe_conv_id") or "").strip()
    opus_id = (prov.get("opus_probe_conv_id") or "").strip()
    if not opus_id:
        return "legacy_single_probe", None
    if not sonnet_id:
        return "failed", "missing Sonnet probe ID"
    if jira_util_mod._normalize_probe_id(sonnet_id) == jira_util_mod._normalize_probe_id(opus_id):
        return "failed", f"Sonnet and Opus probe IDs must be distinct ({sonnet_id[:8]})"

    def _lookup(pid):
        if pid not in cache:
            try:
                cache[pid] = resolver_fn(pid) or {}
            except Exception:
                cache[pid] = {}
        return cache[pid]

    failures = []
    both_verified = True
    for lbl, pid, exp_pm in (("Sonnet", sonnet_id, "MODEL_PLACEHOLDER_M405"), ("Opus", opus_id, "MODEL_PLACEHOLDER_M402")):
        meta = _lookup(pid)
        pm = (meta.get("plan_model") or "").strip()
        steps = meta.get("planner_steps")
        if pm and pm != exp_pm:
            failures.append(f"{lbl} {pid[:8]} plan_model={pm}!={exp_pm}")
        if steps is not None and int(steps) != 0:
            failures.append(f"{lbl} {pid[:8]} planner_steps={steps}!=0")
        if not (pm == exp_pm and steps is not None and int(steps) == 0):
            both_verified = False
    if failures:
        return "failed", "; ".join(failures)
    return ("verified" if both_verified else "unverified_offline"), None


def compute_independent_stage6_metrics(
    issues,
    queued_ticket_keys=None,
    queue_path=None,
    followup_issue_types_by_key=None,
    probe_metadata_resolver=None,
    verify_probe_metadata=True,
):
    """
    Compute Stage 6 second-vendor independence rate (ATT-9902 / ATT-9546 / ATT-10105 / ATT-10502 / ATT-10563) across Jira issues,
    plus per-reviewer-model stratification (stage6_by_reviewer_model, ATT-10767).
    Evaluates the latest [STAGE6-PROVENANCE ...] comment per ticket for verdict metrics, scans ALL Stage 6
    provenance rows per tier-a ticket for cross-ticket stale probe conversation ID reuse (ATT-10050 S-01 / Q50-02,
    deduplicating per-ticket so intra-ticket bounce reuse is not double-counted, and recognizing valid <= 60 min
    same-window circuit-breaker citations per ATT-10563), and optionally cross-checks tier-a independent=false
    tickets against post_hoc_claude_rereview_queue.md (ATT-10501 / Q50-01).
    `independent_stage6_rate` measures the Tier-A second-vendor independence percentage (0.0..100.0),
    or None when no Tier-A tickets carry Stage 6 provenance.
    """
    tier_a_total = 0
    tier_a_independent = 0
    tier_a_fallback = 0
    tier_a_fallback_with_quota_probe = 0
    tier_a_verified_plan_model = 0
    tier_a_fallback_by_reason = {
        "claude_quota_exhausted": 0,
        "anthropic_upstream_outage": 0,
        "unsanctioned_other": 0,
    }
    probe_id_occurrences = {}
    all_tagged_total = 0
    all_independent = 0
    tier_a_non_independent_keys = []
    stage6_by_reviewer_model = {}
    dual_probe_rows_count = 0
    dual_probe_verified_count = 0
    single_probe_legacy_count = 0
    dual_probe_verification_failures = []
    probe_meta_cache = {}

    queue_key_set = None
    if queued_ticket_keys is not None:
        queue_key_set = {str(k).strip().upper() for k in queued_ticket_keys if str(k).strip()}
    elif queue_path is not None:
        q_info = read_post_hoc_rereview_queue(queue_path=queue_path)
        if q_info is not None:
            queue_key_set = {str(k).strip().upper() for k in (q_info.get("ticket_keys") or []) if str(k).strip()}
        else:
            queue_key_set = set()

    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import jira_util

    for issue in (issues or []):
        issue_key = str((issue or {}).get("key") or "UNKNOWN")
        fields = issue.get("fields") or {}
        comments = issue.get("comments") or (fields.get("comment") or {}).get("comments") or []
        prov_list = parse_stage6_provenance_from_comments(comments)
        if not prov_list:
            continue
        prov = prov_list[-1]
        vendor = (prov.get("vendor") or "").strip().lower()
        author_vendor = (prov.get("author_vendor") or "google").strip().lower()
        plan_model = (prov.get("plan_model") or "").strip()
        fallback = (prov.get("fallback") or "none").strip().lower()
        quota_probe = (prov.get("quota_probe") or "").strip()

        plan_vendor_ok = True
        if plan_model and plan_model in KNOWN_STAGE6_PLAN_MODEL_VENDORS:
            plan_vendor_ok = KNOWN_STAGE6_PLAN_MODEL_VENDORS[plan_model] == vendor

        is_independent = (
            (prov.get("independent") or "").strip().lower() == "true"
            and vendor not in ("", "unspecified", author_vendor)
            and plan_vendor_ok
        )

        all_tagged_total += 1
        if is_independent:
            all_independent += 1

        model_name = (prov.get("model") or "").strip()
        bucket_key = (
            plan_model
            if plan_model and plan_model.lower() not in ("unspecified", "none", "null")
            else (model_name if model_name and model_name.lower() not in ("unspecified", "none", "null") else "unspecified")
        )
        m_bucket = stage6_by_reviewer_model.setdefault(
            bucket_key,
            {
                "evaluated_tickets": 0,
                "bounced_tickets": 0,
                "bounce_rate_percent": 0.0,
                "accepted_clean": 0,
                "accepted_with_bug_escape": 0,
                "accepted_with_refinement": 0,
                "accepted_total": 0,
            },
        )
        m_bucket["evaluated_tickets"] += 1
        if jira_util.count_final_review_bounces(comments) > 0:
            m_bucket["bounced_tickets"] += 1
        st_lower = ((fields.get("status") or {}).get("name") or "").strip().lower()
        if st_lower == "erledigt":
            m_bucket["accepted_total"] += 1
            acc = classify_po_acceptance_buckets([issue], followup_issue_types_by_key=followup_issue_types_by_key)
            m_bucket["accepted_clean"] += int(acc.get("clean_accepted", 0) or 0)
            m_bucket["accepted_with_bug_escape"] += int(acc.get("accepted_with_bug_escape", 0) or 0)
            m_bucket["accepted_with_refinement"] += int(acc.get("accepted_with_refinement", 0) or 0)

        if jira_util.extract_risk_tier(issue) == "tier-a":
            tier_a_total += 1
            if is_independent:
                tier_a_independent += 1
            if (prov.get("independent") or "").strip().lower() == "false":
                tier_a_non_independent_keys.append(issue_key.upper())
            if fallback not in ("", "none"):
                tier_a_fallback += 1
                if fallback in ALLOWED_STAGE6_FALLBACK_REASONS:
                    tier_a_fallback_by_reason[fallback] += 1
                else:
                    tier_a_fallback_by_reason["unsanctioned_other"] += 1
                if quota_probe and quota_probe.lower() != "unverified":
                    tier_a_fallback_with_quota_probe += 1
                if fallback == "anthropic_upstream_outage":
                    res_fn = probe_metadata_resolver or (
                        jira_util.resolve_agentapi_conversation_provenance if verify_probe_metadata else (lambda _cid: {})
                    )
                    dp_status, dp_reason = _verify_stage6_outage_probes(prov, jira_util, res_fn, probe_meta_cache)
                    if dp_status == "legacy_single_probe":
                        single_probe_legacy_count += 1
                    else:
                        dual_probe_rows_count += 1
                        if dp_status == "verified":
                            dual_probe_verified_count += 1
                        elif dp_status == "failed":
                            dual_probe_verification_failures.append({
                                "ticket": issue_key.upper(),
                                "reason": dp_reason,
                                "sonnet_probe_conv_id": prov.get("sonnet_probe_conv_id") or prov.get("probe_conv_id"),
                                "opus_probe_conv_id": prov.get("opus_probe_conv_id"),
                            })
            for row_prov in prov_list:
                row_fb = (row_prov.get("fallback") or "none").strip().lower()
                if row_fb not in ("", "none") or any(row_prov.get(k) for k in ("probe_conv_id", "sonnet_probe_conv_id", "opus_probe_conv_id")):
                    for pid in jira_util.extract_stage6_probe_ids(row_prov):
                        probe_id_occurrences.setdefault(pid, []).append((issue_key.upper(), row_prov))
            if plan_model or prov.get("conv_id"):
                tier_a_verified_plan_model += 1

    cb_window_minutes = getattr(jira_util, "STAGE6_CIRCUIT_BREAKER_WINDOW_MINUTES", 60)
    reused_probe_ids = []
    circuit_breaker_probe_ids = []
    for pid, occs in sorted(probe_id_occurrences.items()):
        distinct_tickets = {k for k, _ in occs}
        if len(distinct_tickets) < 2:
            continue
        if _is_valid_circuit_breaker_probe_reuse(occs, jira_util, window_minutes=cb_window_minutes):
            circuit_breaker_probe_ids.append(pid)
        else:
            reused_probe_ids.append(pid)
    missing_from_queue_keys = (
        sorted(set(tier_a_non_independent_keys) - queue_key_set)
        if queue_key_set is not None
        else []
    )
    for m_bucket in stage6_by_reviewer_model.values():
        ev = m_bucket["evaluated_tickets"]
        m_bucket["bounce_rate_percent"] = round(100.0 * m_bucket["bounced_tickets"] / ev, 1) if ev > 0 else 0.0

    rate = round(100.0 * tier_a_independent / tier_a_total, 1) if tier_a_total > 0 else None
    return {
        "independent_stage6_rate": rate,
        "tier_a_total": tier_a_total,
        "tier_a_independent": tier_a_independent,
        "tier_a_fallback": tier_a_fallback,
        "tier_a_fallback_with_quota_probe": tier_a_fallback_with_quota_probe,
        "tier_a_fallback_by_reason": tier_a_fallback_by_reason,
        "tier_a_outage_fallbacks": tier_a_fallback_by_reason["anthropic_upstream_outage"],
        "stale_probe_reuse_count": len(reused_probe_ids),
        "reused_probe_ids": reused_probe_ids,
        "circuit_breaker_probe_reuse_count": len(circuit_breaker_probe_ids),
        "circuit_breaker_probe_ids": circuit_breaker_probe_ids,
        "tier_a_verified_plan_model": tier_a_verified_plan_model,
        "all_tagged_total": all_tagged_total,
        "all_independent": all_independent,
        "queue_crosscheck_enabled": queue_key_set is not None,
        "missing_from_rereview_queue_count": len(missing_from_queue_keys) if queue_key_set is not None else None,
        "missing_from_rereview_queue_keys": missing_from_queue_keys,
        "stage6_by_reviewer_model": stage6_by_reviewer_model,
        "dual_probe_rows_count": dual_probe_rows_count,
        "dual_probe_verified_count": dual_probe_verified_count,
        "single_probe_legacy_count": single_probe_legacy_count,
        "dual_probe_verification_failures": dual_probe_verification_failures,
        "dual_probe_verification_failure_count": len(dual_probe_verification_failures),
        "population_definition": {
            "numerator": "tier_a_independent (latest [STAGE6-PROVENANCE ...] comment per tier-a issue with independent=true, vendor != author_vendor, and matching plan_model vendor)",
            "denominator": "tier_a_total (tier-a issues in evaluated population carrying >= 1 [STAGE6-PROVENANCE ...] comment)",
            "rate_formula": "round(100.0 * tier_a_independent / tier_a_total, 1) if tier_a_total > 0 else None",
        },
    }


def read_post_hoc_rereview_queue(queue_path=DEFAULT_POST_HOC_REREVIEW_QUEUE_PATH):
    """
    Parse docs/engineering/qa_audits/post_hoc_claude_rereview_queue.md (ATT-10105 AC4, ATT-10516 AC3)
    and return deterministic counts by priority/status, P0-first next queue order,
    provenance coverage, and Claude defect-catch rate for PO weekly visibility.
    Returns None when the queue file does not exist.
    """
    if not queue_path or not os.path.isfile(queue_path):
        return None
    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import jira_util

    parsed_rows = jira_util.parse_post_hoc_rereview_queue_rows(queue_path=queue_path, repo_root=REPO_ROOT)
    total = len(parsed_rows)
    pending = 0
    completed = 0
    completed_audited = 0
    completed_with_provenance = 0
    defects_caught_tickets = 0
    defects_caught_total = 0
    defect_ticket_keys = []
    seen_defect_keys = set()
    p0_pending_keys = []
    p0_total = 0
    p0_completed = 0
    all_keys = []
    by_priority = {}
    pending_rows_for_order = []

    for row in parsed_rows:
        prio = row["priority"]
        key = row["ticket"]
        status = row["status"]
        all_keys.append(key)
        bucket = by_priority.setdefault(
            prio, {"total": 0, "pending": 0, "completed": 0, "defects_caught": 0}
        )
        bucket["total"] += 1
        if prio == "P0":
            p0_total += 1
        if status in ("COMPLETED", "DONE", "WAIVED"):
            completed += 1
            bucket["completed"] += 1
            if prio == "P0":
                p0_completed += 1
            if status in ("COMPLETED", "DONE"):
                completed_audited += 1
                if row.get("conv_id") and row.get("plan_model") in jira_util.ALLOWED_POST_HOC_CLAUDE_PLAN_MODELS:
                    completed_with_provenance += 1
                row_defects = max(int(row.get("defects") or 0), len(row.get("followups") or []))
                if row_defects > 0:
                    defects_caught_tickets += 1
                    defects_caught_total += row_defects
                    bucket["defects_caught"] += row_defects
                for fk in row.get("followups") or []:
                    if fk not in seen_defect_keys:
                        seen_defect_keys.add(fk)
                        defect_ticket_keys.append(fk)
        else:
            pending += 1
            bucket["pending"] += 1
            if status == "PENDING":
                pending_rows_for_order.append(row)
            if prio == "P0":
                p0_pending_keys.append(key)

    pending_rows_for_order.sort(key=lambda r: (r["priority_rank"], r["line_no"]))
    completion_rate = round((completed / total) * 100.0, 1) if total > 0 else None
    catch_rate = (
        round((defects_caught_tickets / completed_audited) * 100.0, 1)
        if completed_audited > 0
        else None
    )
    return {
        "path": os.path.relpath(queue_path, REPO_ROOT) if queue_path.startswith(REPO_ROOT) else queue_path,
        "total": total,
        "pending": pending,
        "completed": completed,
        "completed_audited": completed_audited,
        "completed_with_provenance": completed_with_provenance,
        "completed_missing_provenance": completed_audited - completed_with_provenance,
        "completion_rate_percent": completion_rate,
        "defects_caught_tickets": defects_caught_tickets,
        "defects_caught_total": defects_caught_total,
        "claude_defect_catch_rate_percent": catch_rate,
        "defect_ticket_keys": defect_ticket_keys,
        "p0_total": p0_total,
        "p0_completed": p0_completed,
        "p0_pending": len(p0_pending_keys),
        "p0_pending_keys": p0_pending_keys,
        "next_p0_first_keys": [r["ticket"] for r in pending_rows_for_order],
        "ticket_keys": all_keys,
        "by_priority": by_priority,
    }


def _is_excluded_scorecard_issue(issue):
    """Return True if issue is a Subtask/Sub-task, Epic, or retro ceremony container."""
    fields = (issue or {}).get("fields") or {}
    itype = fields.get("issuetype") or {}
    if itype.get("subtask") is True:
        return True
    itype_name = str(itype.get("name") or "").strip().lower()
    if itype_name in ("sub-task", "subtask", "unteraufgabe", "epic"):
        return True
    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import sprint_metrics

    return sprint_metrics.is_ceremony_retro_ticket(issue)


def _classify_issue_schicht_cohort(issue, start_date, end_date):
    """
    Classify a Jira parent issue into its Schicht cohort relative to [start_date, end_date]
    from customfield_10020 sprint metadata (ignoring undated queue sprints 447/453/454).
    """
    fields = (issue or {}).get("fields") or {}
    sprints = fields.get("customfield_10020") or []
    dated = []
    for sp in sprints:
        if not isinstance(sp, dict):
            continue
        m = SPRINT_DATE_RE.match(str(sp.get("name") or "").strip())
        if m:
            try:
                dated.append(dt.date.fromisoformat(m.group(1)))
            except ValueError:
                pass
    if not dated:
        return "non_schicht_or_undated"
    if any(start_date <= d <= end_date for d in dated):
        return "in_window_schicht"
    latest = max(dated)
    if latest < start_date:
        return "prior_week_schicht_updated_in_window"
    return "later_schicht_updated_in_window"


def _extract_regression_sources_from_issue(issue, repo_root=REPO_ROOT):
    """Extract referenced ATT-xxxx source keys from 'Regression from ATT-xxxx' text and local analysis/ticket docs."""
    key = str((issue or {}).get("key") or "").strip().upper()
    fields = (issue or {}).get("fields") or {}
    sources = []
    seen = set()

    def _scan_text(txt):
        if not txt:
            return
        for m in REGRESSION_FROM_ATT_RE.finditer(txt):
            src = m.group(1).upper()
            if src != key and src not in seen:
                seen.add(src)
                sources.append(src)

    _scan_text(str(fields.get("summary") or ""))
    raw_desc = fields.get("description")
    if raw_desc:
        _scan_text(_extract_comment_text(raw_desc))
    if repo_root and key:
        for rel in (
            os.path.join("docs", "engineering", "analysis", f"{key}_analysis.md"),
            os.path.join("docs", "engineering", "tickets", f"{key}.md"),
        ):
            cand = os.path.join(repo_root, rel)
            if os.path.isfile(cand):
                try:
                    with open(cand, "r", encoding="utf-8", errors="replace") as fh:
                        _scan_text(fh.read())
                except OSError:
                    pass
    return sources


def collect_escaped_regressions(
    in_window_bugs,
    followups=None,
    po_bug_details=None,
    repo_root=REPO_ROOT,
    start_date=None,
    end_date=None,
):
    """
    Detect escaped regression Bugs (ATT-10788 / Q51-01):
      1. Bugs carrying 'Regression from ATT-xxxx' in Jira summary/description or local analysis/ticket doc, OR
      2. Bugs linked as po-review-followup / Follow-up Bugs (including cross-week parent regressions).
    Deduplicates multi-signal hits and returns bug keys + referenced source ATT-xxxx keys.
    """
    bug_keys = []
    seen_bugs = set()
    source_keys = []
    seen_sources = set()

    def _add_bug(bkey, srcs):
        if not bkey:
            return
        norm_b = str(bkey).strip().upper()
        if norm_b not in seen_bugs:
            seen_bugs.add(norm_b)
            bug_keys.append(norm_b)
        for src in srcs:
            norm_s = str(src).strip().upper()
            if norm_s and norm_s != norm_b and norm_s not in seen_sources:
                seen_sources.add(norm_s)
                source_keys.append(norm_s)

    candidates = list(in_window_bugs or [])
    if followups:
        for iss in followups:
            fields = (iss or {}).get("fields") or {}
            if ((fields.get("issuetype") or {}).get("name") or "").strip().lower() != "bug":
                continue
            created = str(fields.get("created") or "")[:10]
            if start_date and end_date and len(created) == 10:
                try:
                    cdate = dt.date.fromisoformat(created)
                    if not (start_date <= cdate <= end_date):
                        continue
                except ValueError:
                    continue
            elif start_date and end_date and not created:
                continue
            candidates.append(iss)

    for iss in candidates:
        if _is_excluded_scorecard_issue(iss):
            continue
        fields = (iss or {}).get("fields") or {}
        if ((fields.get("issuetype") or {}).get("name") or "").strip().lower() != "bug":
            continue
        labels = {str(l).strip().lower() for l in (fields.get("labels") or [])}
        reg_sources = _extract_regression_sources_from_issue(iss, repo_root=repo_root)
        followup_parents = []
        for lk in (fields.get("issuelinks") or []):
            if str((lk.get("type") or {}).get("name") or "").strip().lower() == "follow-up":
                outw = (lk.get("outwardIssue") or {}).get("key")
                if outw:
                    followup_parents.append(outw.upper())
        if reg_sources or ("po-review-followup" in labels) or followup_parents:
            _add_bug(iss.get("key"), reg_sources + followup_parents)

    if po_bug_details:
        for bkey in (po_bug_details.get("bug_keys") or []):
            _add_bug(bkey, [])

    return {
        "escaped_regressions_count": len(bug_keys),
        "escaped_regression_bug_keys": bug_keys,
        "escaped_regression_source_keys": source_keys,
    }


def collect_jira_metrics(
    start_date,
    end_date,
    role="coordinator",
    post_hoc_rereview_queue_path=DEFAULT_POST_HOC_REREVIEW_QUEUE_PATH,
    repo_root=REPO_ROOT,
):
    """Query Jira for process-escape bugs, escaped regressions, field bugs, tier breakdown, Stage 6 provenance, and 3-way PO acceptance split."""
    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import jira_util
    import sprint_metrics

    config = jira_util.get_config()
    end_plus_one = (end_date + dt.timedelta(days=1)).isoformat()
    start_s = start_date.isoformat()

    escape_jql = f"project = ATT AND (labels = process-escape OR issuetype = Bug) AND created >= '{start_s}' AND created < '{end_plus_one}'"
    escape_candidates = jira_util.paged_jql_search(
        escape_jql,
        ["summary", "status", "labels", "issuetype", "description", "issuelinks"],
        role=role,
        config=config,
    )
    escapes = []
    in_window_bugs = []
    for iss in (escape_candidates or []):
        fields = (iss or {}).get("fields") or {}
        labels_present = "labels" in fields
        labels_norm = {str(l).strip().lower() for l in (fields.get("labels") or [])}
        if (not labels_present) or ("process-escape" in labels_norm):
            escapes.append(iss)
        if ((fields.get("issuetype") or {}).get("name") or "").strip().lower() == "bug":
            in_window_bugs.append(iss)

    field_jql = f"project = ATT AND issuetype = Bug AND labels = field-escape AND created >= '{start_s}' AND created < '{end_plus_one}'"
    field_bugs = jira_util.paged_jql_search(field_jql, ["summary", "status", "labels"], role=role, config=config)

    tier_jql = (
        f"project = ATT AND issuetype not in subTaskIssueTypes() AND status in ('Final Review (Human)', 'Erledigt') "
        f"AND updated >= '{start_s}' AND updated < '{end_plus_one}'"
    )
    tier_issues = jira_util.paged_jql_search(
        tier_jql,
        [
            "summary", "issuetype", "labels", "status", "issuelinks", "comment",
            "customfield_10020", jira_util.STORY_POINTS_FIELD, jira_util.RISK_TIER_FIELD_ID,
        ],
        role=role,
        config=config,
    )
    parent_issues = [iss for iss in (tier_issues or []) if not _is_excluded_scorecard_issue(iss)]
    tiers = {t: {"tickets": 0, "story_points": 0.0} for t in ("tier-a", "tier-b", "tier-c", "unclassified")}
    tier_cohort_breakdown = {
        "in_window_schicht": 0,
        "prior_week_schicht_updated_in_window": 0,
        "later_schicht_updated_in_window": 0,
        "non_schicht_or_undated": 0,
    }
    tier_status_breakdown = {"erledigt": 0, "final_review_human": 0}
    accepted_issues = []
    for issue in parent_issues:
        fields = issue.get("fields") or {}
        tier_key = jira_util.extract_risk_tier(issue) or "unclassified"
        sp_raw = fields.get(jira_util.STORY_POINTS_FIELD)
        sp_val = float(sp_raw) if sp_raw is not None else 0.0
        tiers[tier_key]["tickets"] += 1
        tiers[tier_key]["story_points"] = round(tiers[tier_key]["story_points"] + sp_val, 1)
        cohort = _classify_issue_schicht_cohort(issue, start_date, end_date)
        tier_cohort_breakdown[cohort] += 1
        st_lower = ((fields.get("status") or {}).get("name") or "").strip().lower()
        if st_lower == "erledigt":
            accepted_issues.append(issue)
            tier_status_breakdown["erledigt"] += 1
        else:
            tier_status_breakdown["final_review_human"] += 1

    followup_jql = "project = ATT AND labels = po-review-followup"
    followups = jira_util.paged_jql_search(
        followup_jql,
        ["issuetype", "labels", "summary", "description", "issuelinks", "created"],
        role=role,
        config=config,
    )
    followup_types = {
        i["key"]: ((i.get("fields") or {}).get("issuetype") or {}).get("name", "")
        for i in followups
    }

    beifang_fields = ["summary", "issuetype", "labels", "status", "issuelinks", "created"]
    beifang_jql_primary = (
        f"project = ATT AND (labels = review-beifang OR issueLinkType = Beifang) "
        f"AND created >= '{start_s}' AND created < '{end_plus_one}'"
    )
    beifang_jql_fallback = (
        f"project = ATT AND labels = review-beifang "
        f"AND created >= '{start_s}' AND created < '{end_plus_one}'"
    )
    try:
        beifang_issues = jira_util.paged_jql_search(
            beifang_jql_primary,
            beifang_fields,
            role=role,
            config=config,
        )
    except StopIteration:
        beifang_issues = []
    except Exception:
        try:
            beifang_issues = jira_util.paged_jql_search(
                beifang_jql_fallback,
                beifang_fields,
                role=role,
                config=config,
            )
        except StopIteration:
            beifang_issues = []

    non_accepted_po_fields = ["summary", "issuetype", "labels", "status", "issuelinks", "comment", "updated"]
    non_accepted_po_jql_primary = (
        f"project = ATT AND issuetype not in subTaskIssueTypes() "
        f"AND status != 'Erledigt' "
        f"AND updated >= '{start_s}' AND updated < '{end_plus_one}' "
        f"AND (status = Abgelehnt OR comment ~ '\"PO Review\"' OR comment ~ '\"Revision needed\"' OR labels = resolution-rejected)"
    )
    non_accepted_po_jql_fallback = (
        f"project = ATT AND issuetype not in subTaskIssueTypes() "
        f"AND status != 'Erledigt' "
        f"AND updated >= '{start_s}' AND updated < '{end_plus_one}' "
        f"AND (comment ~ '\"PO Review\"' OR labels = resolution-rejected)"
    )
    try:
        non_accepted_po_raw = jira_util.paged_jql_search(
            non_accepted_po_jql_primary,
            non_accepted_po_fields,
            role=role,
            config=config,
        )
    except StopIteration:
        non_accepted_po_raw = []
    except Exception:
        try:
            non_accepted_po_raw = jira_util.paged_jql_search(
                non_accepted_po_jql_fallback,
                non_accepted_po_fields,
                role=role,
                config=config,
            )
        except (StopIteration, Exception):
            non_accepted_po_raw = []
    non_accepted_po_issues = [
        iss for iss in (non_accepted_po_raw or []) if not _is_excluded_scorecard_issue(iss)
    ]

    po_acceptance_split = classify_po_acceptance_buckets(accepted_issues, followup_types)
    po_bug_details = sprint_metrics.collect_po_review_bug_followup_details(accepted_issues, followup_types)
    reviewed_scope_issues = list(parent_issues) + list(non_accepted_po_issues)
    po_review_yield, continuous_po_reviews = sprint_metrics.collect_po_review_yield_and_continuous_stats(
        reviewed_scope_issues=reviewed_scope_issues,
        accepted_issues=accepted_issues,
        po_acceptance_split=po_acceptance_split,
        followup_issue_types_by_key=followup_types,
        followup_issues=followups,
        beifang_issues=beifang_issues,
        include_beifang_from_parent_links=False,
        start_date=start_date,
        end_date=end_date,
    )
    escaped_regressions = collect_escaped_regressions(
        in_window_bugs,
        followups=followups,
        po_bug_details=po_bug_details,
        repo_root=repo_root,
        start_date=start_date,
        end_date=end_date,
    )
    escape_bug_keys = [i["key"] for i in escapes]
    combined_escape_keys = list(escape_bug_keys)
    seen_combined = {k.upper() for k in combined_escape_keys}
    for ek in escaped_regressions["escaped_regression_bug_keys"]:
        if ek.upper() not in seen_combined:
            seen_combined.add(ek.upper())
            combined_escape_keys.append(ek)
    stage6_provenance = compute_independent_stage6_metrics(
        parent_issues,
        queue_path=post_hoc_rereview_queue_path,
        followup_issue_types_by_key=followup_types,
    )

    return {
        "process_escape_bugs_count": len(escapes),
        "process_escape_bug_keys": escape_bug_keys,
        "escaped_regressions_count": escaped_regressions["escaped_regressions_count"],
        "escaped_regression_bug_keys": escaped_regressions["escaped_regression_bug_keys"],
        "escaped_regression_source_keys": escaped_regressions["escaped_regression_source_keys"],
        "total_process_escapes_count": len(combined_escape_keys),
        "field_escape_bugs_count": len(field_bugs),
        "field_escape_bug_keys": [i["key"] for i in field_bugs],
        "po_review_bug_followup_parent_keys": po_bug_details["parent_keys"],
        "po_review_bug_followup_bug_keys": po_bug_details["bug_keys"],
        "tiers": tiers,
        "tier_cohort_breakdown": tier_cohort_breakdown,
        "tier_status_breakdown": tier_status_breakdown,
        "po_acceptance_split": po_acceptance_split,
        "po_review_yield": po_review_yield,
        "continuous_po_reviews": continuous_po_reviews,
        "independent_stage6_rate": stage6_provenance["independent_stage6_rate"],
        "stage_6_provenance": stage6_provenance,
        "stage6_by_reviewer_model": stage6_provenance["stage6_by_reviewer_model"],
        "queries": {
            "tier_jql": tier_jql,
            "escape_jql": escape_jql,
            "field_jql": field_jql,
            "followup_jql": followup_jql,
            "beifang_jql": beifang_jql_primary,
            "non_accepted_po_jql": non_accepted_po_jql_primary,
            "excludes": ["Sub-tasks", "Epics", "Review & Retro", "Wochen Review & Retro"],
        },
    }


def _delta(current, baseline):
    if current is None or baseline is None:
        return None
    return round(float(current) - float(baseline), 2)


def summarize_flake_register(
    flake_register_path=DEFAULT_FLAKE_REGISTER_JSONL,
    iso_week=None,
    start_date=None,
    end_date=None,
    repeat_threshold=2,
):
    """
    Summarize flake_register.jsonl for the weekly scorecard (ATT-10107 / Q49-06):
    counts total/weekly/open flake events and surfaces repeat offenders (>= repeat_threshold).
    """
    records = []
    if flake_register_path and os.path.isfile(flake_register_path):
        with open(flake_register_path, "r", encoding="utf-8", errors="replace") as f:
            for line in f:
                s = line.strip()
                if not s:
                    continue
                try:
                    records.append(json.loads(s))
                except json.JSONDecodeError:
                    continue

    def _in_week(rec):
        if iso_week and rec.get("iso_week") == iso_week:
            return True
        if start_date and end_date:
            dstr = str(rec.get("passed_at_utc") or rec.get("failed_at_utc") or "")[:10]
            if len(dstr) == 10:
                try:
                    d = dt.date.fromisoformat(dstr)
                    return start_date <= d <= end_date
                except ValueError:
                    pass
        return False

    by_test = {}
    authentic_events = 0
    weekly_events = 0
    open_events = 0
    not_a_flake_events = 0
    closed_events = 0
    for rec in records:
        tid = str(rec.get("test_id") or "").strip()
        if not tid:
            continue
        status = str(rec.get("root_cause_status") or "open").strip().lower()
        if status == "not_a_flake":
            not_a_flake_events += 1
            continue
        authentic_events += 1
        in_wk = _in_week(rec)
        if in_wk:
            weekly_events += 1
        if status == "open":
            open_events += 1
        elif status == "closed":
            closed_events += 1
            continue
        bucket = by_test.setdefault(tid, {
            "test_id": tid,
            "domain": rec.get("domain"),
            "tst_id": rec.get("tst_id"),
            "occurrences": 0,
            "weekly_occurrences": 0,
            "tickets": set(),
            "root_cause_status": status,
        })
        bucket["occurrences"] += 1
        if in_wk:
            bucket["weekly_occurrences"] += 1
        if rec.get("ticket_key"):
            bucket["tickets"].add(str(rec["ticket_key"]))
        if rec.get("tst_id") and not bucket["tst_id"]:
            bucket["tst_id"] = rec.get("tst_id")
        bucket["root_cause_status"] = status

    repeat_offenders = []
    for item in by_test.values():
        if item["occurrences"] >= repeat_threshold:
            repeat_offenders.append({
                "test_id": item["test_id"],
                "domain": item["domain"],
                "tst_id": item["tst_id"],
                "occurrences": item["occurrences"],
                "weekly_occurrences": item["weekly_occurrences"],
                "tickets": sorted(item["tickets"]),
                "root_cause_status": item["root_cause_status"],
            })
    repeat_offenders.sort(key=lambda r: (-r["occurrences"], -r["weekly_occurrences"], r["test_id"]))

    return {
        "total_events": authentic_events,
        "weekly_events": weekly_events,
        "open_events": open_events,
        "not_a_flake_events": not_a_flake_events,
        "closed_events": closed_events,
        "unique_tests": len(by_test),
        "repeat_threshold": repeat_threshold,
        "repeat_offenders_count": len(repeat_offenders),
        "repeat_offenders": repeat_offenders,
    }


def summarize_verified_tst_ratchet(repo_root=REPO_ROOT, ratchet_path=None):
    """
    Summarize legacy [Verified] TST ratchet burn-down progress for the weekly scorecard
    (ATT-10106 / Q49-05). Returns None if the ratchet file is absent.
    """
    target_path = ratchet_path or (
        os.path.join(repo_root, "tools", "verified_tst_ratchet_baseline.json")
        if repo_root
        else DEFAULT_TST_RATCHET_JSON
    )
    if not target_path or not os.path.isfile(target_path):
        return None
    try:
        with open(target_path, "r", encoding="utf-8") as fh:
            raw = json.load(fh)
    except Exception:
        return None

    meta = raw.get("metadata") or {}
    ratchet_leg = raw.get("legacy_comment_only") or []
    ratchet_dl = raw.get("doc_lint_only_excluded") or []
    init_count = int(meta.get("initial_legacy_comment_only_count") or len(ratchet_leg))
    live_count = len(ratchet_leg)
    doc_lint_count = len(ratchet_dl)
    top_domains = []

    docs_tests_dir = os.path.join(repo_root, "docs", "tests") if repo_root else ""
    if docs_tests_dir and os.path.isdir(docs_tests_dir):
        try:
            tools_dir = os.path.dirname(os.path.abspath(__file__))
            if tools_dir not in sys.path:
                sys.path.insert(0, tools_dir)
            import verify_requirement_governance as vrg
            bd = vrg.compute_verified_tst_ratchet_burndown(repo_root=repo_root, ratchet_path=target_path)
            live_count = bd["live_legacy_count"]
            doc_lint_count = bd["doc_lint_only_count"]
            top_domains = [
                {"domain": r["domain"], "remaining": r["live_remaining"], "burned_down": r["burned_down"]}
                for r in bd.get("by_domain", [])[:5]
            ]
        except Exception:
            pass

    if not top_domains:
        dom_counts = Counter(
            str(t).split("-")[1] for t in ratchet_leg if len(str(t).split("-")) >= 3
        )
        top_domains = [
            {"domain": d, "remaining": c, "burned_down": 0}
            for d, c in sorted(dom_counts.items(), key=lambda kv: (-kv[1], kv[0]))[:5]
        ]

    burned = init_count - live_count
    burned_pct = round((burned / init_count) * 100.0, 1) if init_count > 0 else 100.0
    return {
        "initial_legacy_count": init_count,
        "ratchet_file_legacy_count": len(ratchet_leg),
        "live_legacy_count": live_count,
        "burned_down_since_initial": burned,
        "burned_down_pct": burned_pct,
        "doc_lint_only_count": doc_lint_count,
        "top_domains": top_domains,
        "milestones": list(meta.get("burn_down_milestones") or []),
    }


def _safe_nonneg_int(value):
    """Parse a non-negative integer count safely (ignoring bools/None/invalid strings)."""
    if value is None or isinstance(value, bool):
        return 0
    try:
        parsed = int(value)
        return parsed if parsed > 0 else 0
    except (TypeError, ValueError):
        return 0


def _parse_optional_nonneg_int(value):
    """Parse an int or integer-string count (returning None for None/bool/non-integer strings)."""
    if value is None or isinstance(value, bool):
        return None
    if isinstance(value, int):
        return max(0, value)
    if isinstance(value, str):
        s = value.strip()
        if not s:
            return None
        try:
            return max(0, int(s))
        except ValueError:
            return None
    return None


def _extract_weekly_failure_signals(data, breakdown):
    """
    Inspect non-unit weekly test evidence signals (lint, instrumented androidTest,
    critical coverage floors) so summarize_weekly_test_evidence() never downgrades
    a failing baseline to PASS (reconciled) (ATT-11006 / C52-02).
    """
    lint_obj = data.get("lint") if isinstance(data.get("lint"), dict) else {}
    lint_statuses = [
        str(v or "").strip().upper()
        for v in (data.get("lint_status"), lint_obj.get("lint_status"), lint_obj.get("status"))
        if v is not None and str(v).strip()
    ]
    lint_errors = max(
        _safe_nonneg_int(data.get("lint_errors")),
        _safe_nonneg_int(lint_obj.get("lint_errors")),
        _safe_nonneg_int(lint_obj.get("errors")),
    )
    lint_failed = (WEEKLY_VERDICT_FAIL in lint_statuses) or (lint_errors > 0)
    lint_status = (
        WEEKLY_VERDICT_FAIL
        if WEEKLY_VERDICT_FAIL in lint_statuses
        else (lint_statuses[0] if lint_statuses else None)
    )

    instrumented_failures = max(
        _safe_nonneg_int(data.get("instrumented_failures")) + _safe_nonneg_int(data.get("instrumented_errors")),
        _safe_nonneg_int(data.get("android_test_failures")) + _safe_nonneg_int(data.get("android_test_errors")),
        _safe_nonneg_int(data.get("connected_android_test_failures"))
        + _safe_nonneg_int(data.get("connected_android_test_errors")),
    )
    instrumented_failed = instrumented_failures > 0
    inst_statuses = []
    for flat_status_key in ("instrumented_status", "connected_android_test_status", "android_test_status"):
        sv = str(data.get(flat_status_key) or "").strip().upper()
        if sv:
            inst_statuses.append(sv)
            if sv == WEEKLY_VERDICT_FAIL:
                instrumented_failed = True

    inst_blocks = []
    for k in (
        "instrumented_tests",
        "android_instrumented_tests",
        "connected_android_tests",
        "connected_android_test_summary",
        "connectedDebugAndroidTest",
        "androidTest",
        "android_test",
    ):
        if isinstance(data.get(k), dict):
            inst_blocks.append(data[k])
    if isinstance(breakdown, dict):
        for k in ("instrumented", "android_instrumented", "connected_android_tests", "androidTest"):
            if isinstance(breakdown.get(k), dict):
                inst_blocks.append(breakdown[k])

    for block in inst_blocks:
        totals = block.get("totals") if isinstance(block.get("totals"), dict) else {}
        b_fail = max(
            _safe_nonneg_int(block.get("failures")),
            _safe_nonneg_int(block.get("failed")),
            _safe_nonneg_int(block.get("failing_count")),
            _safe_nonneg_int(totals.get("failures")),
            _safe_nonneg_int(totals.get("failed")),
        )
        b_err = max(
            _safe_nonneg_int(block.get("errors")),
            _safe_nonneg_int(totals.get("errors")),
        )
        b_total = max(
            _safe_nonneg_int(block.get("total")),
            _safe_nonneg_int(block.get("ran")),
            _safe_nonneg_int(totals.get("tests")),
            _safe_nonneg_int(totals.get("total")),
        )
        b_skipped = max(
            _safe_nonneg_int(block.get("skipped")),
            _safe_nonneg_int(totals.get("skipped")),
        )
        raw_passed = block.get("passed")
        if raw_passed is None and "passed" in totals:
            raw_passed = totals.get("passed")
        p_int = _parse_optional_nonneg_int(raw_passed)
        if b_fail == 0 and b_err == 0 and b_total > 0 and p_int is not None:
            if p_int + b_skipped < b_total:
                b_fail = b_total - b_skipped - p_int

        instrumented_failures = max(instrumented_failures, b_fail + b_err)
        b_status = str(
            block.get("status") or block.get("overall_result") or block.get("verdict") or ""
        ).strip().upper()
        if b_status:
            inst_statuses.append(b_status)
        if b_fail > 0 or b_err > 0 or b_status == WEEKLY_VERDICT_FAIL or block.get("passed") is False:
            instrumented_failed = True

    instrumented_status = (
        WEEKLY_VERDICT_FAIL
        if instrumented_failed
        else (inst_statuses[0] if inst_statuses else None)
    )

    cov = data.get("coverage") if isinstance(data.get("coverage"), dict) else {}
    cov_measured = cov.get("measured", True) is not False
    cf_statuses = []
    if data.get("critical_floors_status") is not None and str(data.get("critical_floors_status")).strip():
        cf_statuses.append(str(data.get("critical_floors_status")).strip().upper())
    if cov_measured and cov.get("critical_floors_status") is not None and str(cov.get("critical_floors_status")).strip():
        cf_statuses.append(str(cov.get("critical_floors_status")).strip().upper())
    critical_floors_failed = (
        (WEEKLY_VERDICT_FAIL in cf_statuses)
        or (cov_measured and cov.get("critical_floors_passed") is False)
        or (data.get("critical_floors_passed") is False)
    )
    critical_floors_status = (
        WEEKLY_VERDICT_FAIL
        if critical_floors_failed
        else (cf_statuses[0] if cf_statuses else None)
    )

    return {
        "lint_status": lint_status,
        "lint_errors": lint_errors,
        "lint_failed": lint_failed,
        "instrumented_status": instrumented_status,
        "instrumented_failures": instrumented_failures,
        "instrumented_failed": instrumented_failed,
        "critical_floors_status": critical_floors_status,
        "critical_floors_failed": critical_floors_failed,
    }


def summarize_weekly_test_evidence(iso_week, repo_root=REPO_ROOT, test_evidence_dir=None):
    """
    Reads docs/engineering/test_evidence/weekly_<YYYY>_KW<ww>.json for iso_week and
    extracts the machine-readable overall_result ('PASS', 'PASS (reconciled)', 'FAIL', 'UNKNOWN'),
    rerun provenance, commit/integrated_commit binding, and baseline drift summary (ATT-10512 / AC 4, ATT-11006 / C52-02).
    """
    week_label, _, _ = parse_iso_week(iso_week)
    target_slug = f"weekly_{week_label.replace('-', '_')}"
    ev_dir = test_evidence_dir or (
        os.path.join(repo_root, "docs", "engineering", "test_evidence") if repo_root else ""
    )
    if not ev_dir or not os.path.isdir(ev_dir):
        return None
    json_path = os.path.join(ev_dir, f"{target_slug}.json")
    if not os.path.isfile(json_path):
        return None
    try:
        with open(json_path, "r", encoding="utf-8") as fh:
            data = json.load(fh)
    except Exception:
        return None
    if not isinstance(data, dict):
        return None

    ut = data.get("unit_tests") or {}
    total = int(ut.get("total", 0) or 0)
    passed = int(ut.get("passed", 0) or 0)
    failures = int(ut.get("failures", 0) or 0)
    errors = int(ut.get("errors", 0) or 0)
    rp = data.get("rerun_provenance") or {}
    fr_failures = int(rp.get("first_run_failures") or 0)
    single_full_green = bool(rp.get("single_full_green_run", False))

    breakdown = data.get("test_totals_breakdown") if isinstance(data.get("test_totals_breakdown"), dict) else {}
    py_data = data.get("python_tests") if isinstance(data.get("python_tests"), dict) else (breakdown.get("python") if isinstance(breakdown.get("python"), dict) else None)
    and_data = data.get("android_tests") if isinstance(data.get("android_tests"), dict) else (breakdown.get("android") if isinstance(breakdown.get("android"), dict) else None)
    py_failures = _safe_nonneg_int((py_data or {}).get("failures"))
    py_errors = _safe_nonneg_int((py_data or {}).get("errors"))
    and_failures = _safe_nonneg_int((and_data or {}).get("failures"))
    and_errors = _safe_nonneg_int((and_data or {}).get("errors"))

    signals = _extract_weekly_failure_signals(data, breakdown)
    raw_verdict = str(data.get("overall_result") or data.get("verdict") or "").strip()
    has_failure = (
        failures > 0
        or errors > 0
        or py_failures > 0
        or py_errors > 0
        or and_failures > 0
        or and_errors > 0
        or raw_verdict.upper() == WEEKLY_VERDICT_FAIL
        or signals["lint_failed"]
        or signals["instrumented_failed"]
        or signals["critical_floors_failed"]
    )
    if has_failure:
        overall_result = WEEKLY_VERDICT_FAIL
    elif total <= 0:
        overall_result = WEEKLY_VERDICT_UNKNOWN
    elif (fr_failures > 0 or bool(rp.get("had_first_run_failures"))) and not single_full_green:
        overall_result = WEEKLY_VERDICT_PASS_RECONCILED
    elif raw_verdict in VALID_WEEKLY_VERDICTS:
        overall_result = raw_verdict
    else:
        overall_result = WEEKLY_VERDICT_PASS

    cov_glob = (data.get("coverage") or {}).get("global") or {}
    drift = data.get("drift_since_baseline")
    py_total = int((py_data or {}).get("total", 0) or 0)
    py_passed = int((py_data or {}).get("passed", 0) or 0)
    if and_data is not None:
        and_total = int(and_data.get("total", 0) or 0)
        and_passed = int(and_data.get("passed", 0) or 0)
    elif py_total > 0:
        and_total = max(0, total - py_total)
        and_passed = max(0, passed - py_passed)
    else:
        and_total = total
        and_passed = passed
    return {
        "target": str(data.get("target") or target_slug),
        "path": json_path,
        "overall_result": overall_result,
        "is_reconciled": overall_result == WEEKLY_VERDICT_PASS_RECONCILED,
        "first_run_failures": fr_failures,
        "single_full_green_run": single_full_green,
        "commit": data.get("commit"),
        "integrated_commit": data.get("integrated_commit"),
        "total_tests": total,
        "passed_tests": passed,
        "android_total_tests": and_total,
        "android_passed_tests": and_passed,
        "python_total_tests": py_total,
        "python_passed_tests": py_passed,
        "unit_tests_is_combined": True,
        "failures": failures,
        "errors": errors,
        "lint_status": signals["lint_status"],
        "lint_errors": signals["lint_errors"],
        "instrumented_status": signals["instrumented_status"],
        "instrumented_failures": signals["instrumented_failures"],
        "critical_floors_status": signals["critical_floors_status"],
        "line_coverage_percent": cov_glob.get("line_percent"),
        "branch_coverage_percent": cov_glob.get("branch_percent"),
        "drift_since_baseline": drift if isinstance(drift, dict) else None,
    }


def evaluate_advisory_efficiency_signals(commits_stats, gates_1_to_5_stats):
    """
    Evaluate non-blocking weekly efficiency health targets (ATT-10666):
      - CommitProd% (commits touching app/src/main/) advisory target >= 65.0%
      - Tier-A Gate 3 first-pass revision rate advisory target < 35.0%
    """
    commits_obj = commits_stats or {}
    total_commits = int(commits_obj.get("total_non_merge_commits", 0) or 0)
    raw_commit_prod = commits_obj.get("commits_touching_production_code_percent")
    commit_prod_pct = float(raw_commit_prod) if (total_commits > 0 and raw_commit_prod is not None) else None

    g15_obj = gates_1_to_5_stats or {}
    per_gate = g15_obj.get("per_gate") or {}
    g3 = per_gate.get("gate_3") or {}
    g3_total = int(g3.get("total_subtasks", 0) or 0)
    g3_rev = int(g3.get("revisions", 0) or 0)
    gate3_rev_pct = round(100.0 * g3_rev / g3_total, 2) if g3_total > 0 else None

    commit_prod_below = commit_prod_pct is not None and commit_prod_pct < ADVISORY_COMMIT_PROD_MIN_PERCENT
    gate3_above = gate3_rev_pct is not None and gate3_rev_pct >= ADVISORY_GATE3_MAX_REVISION_RATE_PERCENT

    warnings = []
    if commit_prod_below:
        warnings.append(
            f"Advisory Efficiency Warning (Non-Blocking): Weekly `CommitProd%` is {commit_prod_pct}% "
            f"(< {ADVISORY_COMMIT_PROD_MIN_PERCENT}% target; {commits_obj.get('commits_touching_production_code', 0)}/{total_commits} commits touched `app/src/main/`)."
        )
    if gate3_above:
        warnings.append(
            f"Advisory Efficiency Warning (Non-Blocking): Tier-A Gate 3 first-pass revision rate is {gate3_rev_pct}% "
            f"(>= {ADVISORY_GATE3_MAX_REVISION_RATE_PERCENT}% target; {g3_rev}/{g3_total} revisions)."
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


def compute_scorecard(
    iso_week,
    repo_root=REPO_ROOT,
    ref="develop",
    process_version="aaa-v2",
    baseline_path=DEFAULT_BASELINE_PATH,
    process_metrics_path=DEFAULT_PROCESS_METRICS_PATH,
    po_sessions_path=DEFAULT_PO_SESSIONS_JSONL,
    flake_register_path=DEFAULT_FLAKE_REGISTER_JSONL,
    ratchet_path=None,
    post_hoc_rereview_queue_path=DEFAULT_POST_HOC_REREVIEW_QUEUE_PATH,
    po_minutes_override=None,
    query_jira=True,
    role="coordinator",
    filter_process_version=False,
    today=None,
    metrics_cache_path=None,
):
    week_label, start_date, end_date = parse_iso_week(iso_week)
    git_stats = collect_git_metrics(repo_root, ref, start_date, end_date)
    pm_stats = aggregate_process_metrics(
        process_metrics_path,
        start_date,
        end_date,
        process_version=process_version if filter_process_version else None,
        cache_path=metrics_cache_path,
    )
    po_minutes = po_minutes_override if po_minutes_override is not None else read_po_minutes(po_sessions_path, week_label)
    flake_summary = summarize_flake_register(
        flake_register_path=flake_register_path,
        iso_week=week_label,
        start_date=start_date,
        end_date=end_date,
    )
    ratchet_summary = summarize_verified_tst_ratchet(repo_root=repo_root, ratchet_path=ratchet_path)
    rereview_queue_summary = read_post_hoc_rereview_queue(queue_path=post_hoc_rereview_queue_path)
    weekly_test_evidence = summarize_weekly_test_evidence(week_label, repo_root=repo_root)

    resolved_git_ref = resolve_git_commit_sha(repo_root, ref)

    if query_jira:
        jira_stats = collect_jira_metrics(
            start_date,
            end_date,
            role=role,
            post_hoc_rereview_queue_path=post_hoc_rereview_queue_path,
            repo_root=repo_root,
        )
    else:
        jira_stats = {
            "process_escape_bugs_count": None,
            "process_escape_bug_keys": [],
            "escaped_regressions_count": None,
            "escaped_regression_bug_keys": [],
            "escaped_regression_source_keys": [],
            "total_process_escapes_count": None,
            "field_escape_bugs_count": None,
            "field_escape_bug_keys": [],
            "po_review_bug_followup_parent_keys": [],
            "po_review_bug_followup_bug_keys": [],
            "tiers": {t: {"tickets": 0, "story_points": 0.0} for t in ("tier-a", "tier-b", "tier-c", "unclassified")},
            "tier_cohort_breakdown": None,
            "tier_status_breakdown": None,
            "independent_stage6_rate": None,
            "stage_6_provenance": None,
            "stage6_by_reviewer_model": None,
            "po_acceptance_split": None,
            "po_review_yield": None,
            "continuous_po_reviews": {
                "individually_reviewed_tickets_count": None,
                "individually_reviewed_ticket_keys": [],
                "accepted_with_po_comment_count": None,
                "non_accepted_with_po_comment_count": None,
                "weekly_session_source": "po_sessions.jsonl",
                "note": (
                    "Weekly PO Decision Session minutes (po_sessions.jsonl) measure only the weekly baseline "
                    "decision session and exclude continuous individual per-ticket PO reviews conducted across the week."
                ),
            },
        }

    baseline = {}
    if baseline_path and os.path.isfile(baseline_path):
        with open(baseline_path, "r", encoding="utf-8") as f:
            baseline = json.load(f)

    b_classes = (baseline.get("effort_split_by_path_class") or {}).get("classes") or {}
    c_classes = git_stats["effort_split"]["classes"]
    b_commits = baseline.get("commits") or {}
    c_commits = git_stats["commits"]
    b_gates = baseline.get("gate_and_review_effectiveness") or {}
    b_g15 = b_gates.get("gates_1_to_5") or {}
    b_g6 = b_gates.get("stage_6_cold_review") or {}
    b_esc = baseline.get("escapes") or {}
    b_tp = baseline.get("throughput_and_cost") or {}

    comparisons = {
        "production_code_share_percent": {
            "baseline": (b_classes.get("production_code") or {}).get("share_percent"),
            "current": c_classes["production_code"]["share_percent"],
        },
        "tests_share_percent": {
            "baseline": (b_classes.get("tests") or {}).get("share_percent"),
            "current": c_classes["tests"]["share_percent"],
        },
        "per_ticket_docs_share_percent": {
            "baseline": (b_classes.get("per_ticket_docs") or {}).get("share_percent"),
            "current": c_classes["per_ticket_docs"]["share_percent"],
        },
        "living_specs_share_percent": {
            "baseline": (b_classes.get("living_specs") or {}).get("share_percent"),
            "current": c_classes["living_specs"]["share_percent"],
        },
        "process_tooling_share_percent": {
            "baseline": (b_classes.get("process_tooling_and_other_docs") or {}).get("share_percent"),
            "current": c_classes["process_tooling_and_other_docs"]["share_percent"],
        },
        "commits_touching_prod_percent": {
            "baseline": b_commits.get("commits_touching_production_code_percent"),
            "current": c_commits["commits_touching_production_code_percent"],
        },
        "gates_1_to_5_revision_rate_percent": {
            "baseline": b_g15.get("revision_rate_percent"),
            "current": pm_stats["gates_1_to_5"]["revision_rate_percent"],
        },
        "stage_6_ticket_bounce_rate_percent": {
            "baseline": b_g6.get("ticket_bounce_rate_percent"),
            "current": pm_stats["stage_6_cold_review"]["ticket_bounce_rate_percent"],
        },
        "independent_stage6_rate": {
            "baseline": b_g6.get("independent_stage6_rate"),
            "current": jira_stats.get("independent_stage6_rate"),
        },
        "process_escape_bugs_count": {
            "baseline": b_esc.get("process_escape_bugs_count"),
            "current": jira_stats["process_escape_bugs_count"],
        },
        "completed_tickets": {
            "baseline": b_tp.get("completed_tickets"),
            "current": pm_stats["throughput"]["completed_tickets"],
        },
        "completed_story_points": {
            "baseline": b_tp.get("completed_story_points"),
            "current": pm_stats["throughput"]["completed_story_points"],
        },
        "mean_wall_minutes_per_ticket": {
            "baseline": b_tp.get("mean_wall_minutes_per_ticket_across_3_lanes"),
            "current": pm_stats["throughput"]["mean_wall_minutes_per_ticket"],
        },
        "po_minutes_weekly": {
            "baseline": (baseline.get("human_po_effort") or {}).get("weekly_po_minutes_measured"),
            "current": po_minutes,
        },
    }
    for item in comparisons.values():
        item["delta"] = _delta(item["current"], item["baseline"])

    end_plus_one_s = (end_date + dt.timedelta(days=1)).isoformat()
    start_s = start_date.isoformat()
    end_s = end_date.isoformat()
    jira_queries = jira_stats.get("queries") or {}
    default_tier_jql = (
        f"project = ATT AND issuetype not in subTaskIssueTypes() AND status in ('Final Review (Human)', 'Erledigt') "
        f"AND updated >= '{start_s}' AND updated < '{end_plus_one_s}'"
    )
    eff_tier_jql = jira_queries.get("tier_jql") or default_tier_jql
    eff_excludes = jira_queries.get("excludes") or ["Sub-tasks", "Epics", "Review & Retro", "Wochen Review & Retro"]

    population_query = {
        "schema_version": "1.0.0",
        "iso_week": week_label,
        "window_start": start_s,
        "window_end": end_s,
        "window_end_exclusive": end_plus_one_s,
        "snapshot_timestamp_field": "recorded_at",
        "git_ref_requested": ref,
        "git_ref_resolved": resolved_git_ref,
        "jira_queried": bool(query_jira),
        "independent_stage6_rate": {
            "numerator": "tier_a_independent (latest [STAGE6-PROVENANCE ...] comment per tier-a issue with independent=true, vendor != author_vendor, and matching plan_model vendor)",
            "denominator": "tier_a_total (tier-a issues in parent_issues carrying >= 1 [STAGE6-PROVENANCE ...] comment)",
            "population_query": eff_tier_jql,
            "excludes": eff_excludes,
            "window_semantics": "updated_in_iso_week_point_in_time_snapshot",
            "reconciliation_note": (
                "Point-in-time snapshot at row 'recorded_at'; re-renders or QA sprint-cohort queries can differ "
                "when tickets are subsequently updated/accepted or filtered by sprint cohort rather than updated timestamp."
            ),
        },
        "tiers": {
            "population_query": eff_tier_jql,
            "excludes": eff_excludes,
            "window_semantics": "updated_in_iso_week_point_in_time_snapshot",
        },
        "po_acceptance_split": {
            "population_query": f"({eff_tier_jql}) AND status = 'Erledigt'",
            "excludes": eff_excludes,
            "window_semantics": "accepted_subset_of_tier_population",
        },
        "throughput": {
            "source": "docs/engineering/metrics/process_metrics.jsonl",
            "window_semantics": f"closed_schicht_records_in_[{start_s},{end_s}]",
        },
        "escapes": {
            "process_escape_query": jira_queries.get("escape_jql") or (
                f"project = ATT AND (labels = process-escape OR issuetype = Bug) AND created >= '{start_s}' AND created < '{end_plus_one_s}'"
            ),
            "field_escape_query": jira_queries.get("field_jql") or (
                f"project = ATT AND issuetype = Bug AND labels = field-escape AND created >= '{start_s}' AND created < '{end_plus_one_s}'"
            ),
            "followup_query": jira_queries.get("followup_jql") or "project = ATT AND labels = po-review-followup",
            "window_semantics": "created_in_iso_week",
        },
        "git_effort_split": {
            "command": f"git log --no-merges --numstat --since='{start_s} 00:00:00' --until='{end_s} 23:59:59' {resolved_git_ref or ref}",
            "excludes": ["docs/engineering/test_evidence/tickets/** (machine_evidence_bundles)"],
        },
        "weekly_test_evidence": {
            "source": f"docs/engineering/test_evidence/weekly_{week_label.replace('-', '_')}.json",
            "unit_tests_is_combined": True,
            "note": "Distinguishes android_tests (Android-only) vs python_tests (Python tooling) vs combined unit_tests total.",
        },
    }

    stage6_cold_review = dict(pm_stats["stage_6_cold_review"])
    stage6_cold_review["independent_stage6_rate"] = jira_stats.get("independent_stage6_rate")
    stage6_cold_review["window_start"] = start_s
    stage6_cold_review["window_end"] = end_s
    stage6_cold_review["population_query"] = population_query["independent_stage6_rate"]
    if jira_stats.get("stage_6_provenance") is not None:
        stage6_cold_review["provenance"] = jira_stats["stage_6_provenance"]
    if jira_stats.get("stage6_by_reviewer_model") is not None:
        stage6_cold_review["by_reviewer_model"] = jira_stats["stage6_by_reviewer_model"]

    po_split = jira_stats.get("po_acceptance_split")
    po_review_yield = jira_stats.get("po_review_yield")
    continuous_po_reviews = dict(jira_stats.get("continuous_po_reviews") or {})
    async_acc_count = int(continuous_po_reviews.get("accepted_with_po_comment_count") or 0)
    async_active_weeks = {week_label} if async_acc_count >= 1 else None
    po_session_status, open_po_deviations = read_po_session_status_and_deviations(
        po_sessions_path, week_label, today=today, async_active_weeks=async_active_weeks
    )
    po_absence = None
    if po_sessions_path:
        try:
            import po_weekly_session as _pws_sc
            po_absence = _pws_sc.get_po_absence_for_iso_week(week_label, po_sessions_path=po_sessions_path)
        except Exception:
            po_absence = None
    continuous_po_reviews["weekly_session_minutes"] = po_minutes
    continuous_po_reviews.setdefault("weekly_session_source", "po_sessions.jsonl")
    continuous_po_reviews["sup10_oversight_active"] = bool(
        po_session_status in ("APPROVED", "ASYNC_ACTIVE") or async_acc_count >= 1
    )
    if po_session_status == "APPROVED" and async_acc_count >= 1:
        continuous_po_reviews["sup10_oversight_mode"] = "SESSION_AND_ASYNC"
    elif po_session_status == "APPROVED":
        continuous_po_reviews["sup10_oversight_mode"] = "WEEKLY_SESSION"
    elif po_session_status == "ASYNC_ACTIVE":
        continuous_po_reviews["sup10_oversight_mode"] = "ASYNC_ACTIVE"
    elif po_session_status == "PLANNED_ABSENCE":
        continuous_po_reviews["sup10_oversight_mode"] = "PLANNED_ABSENCE"
    else:
        continuous_po_reviews["sup10_oversight_mode"] = "NONE"
    tiers = jira_stats["tiers"]
    tier_total_tickets = sum(int((v or {}).get("tickets", 0) or 0) for v in tiers.values())
    tier_total_sp = round(sum(float((v or {}).get("story_points", 0.0) or 0.0) for v in tiers.values()), 1)
    pm_completed_tickets = pm_stats["throughput"]["completed_tickets"]
    pm_completed_sp = pm_stats["throughput"]["completed_story_points"]

    tier_population_reconciliation = {
        "throughput_completed_tickets": pm_completed_tickets,
        "throughput_completed_sp": pm_completed_sp,
        "jira_tier_updated_tickets": tier_total_tickets,
        "jira_tier_updated_sp": tier_total_sp,
        "delta_tickets": tier_total_tickets - pm_completed_tickets,
        "delta_sp": round(tier_total_sp - pm_completed_sp, 1),
        "cohort_breakdown": jira_stats.get("tier_cohort_breakdown"),
        "status_breakdown": jira_stats.get("tier_status_breakdown"),
        "definition_note": (
            "throughput.completed_tickets sums closed Schicht records dated in [window_start, window_end]; "
            "tiers sums Jira parent issues in Final Review (Human)/Erledigt updated in [window_start, window_end] "
            "(including prior-week tickets PO-accepted/updated in-window and non-Schicht items)."
        ),
    }

    advisory_health = evaluate_advisory_efficiency_signals(git_stats["commits"], pm_stats["gates_1_to_5"])

    return {
        "schema_version": "1.0.0",
        "iso_week": week_label,
        "window_start": start_date.isoformat(),
        "window_end": end_date.isoformat(),
        "git_ref": resolved_git_ref,
        "git_ref_requested": ref,
        "process_version": process_version,
        "baseline_iso_week": baseline.get("iso_week", "2026-KW47"),
        "recorded_at": dt.datetime.now(dt.timezone.utc).isoformat(),
        "effort_split": git_stats["effort_split"],
        "commits": git_stats["commits"],
        "gates_1_to_5": pm_stats["gates_1_to_5"],
        "stage_6_cold_review": stage6_cold_review,
        "independent_stage6_rate": jira_stats.get("independent_stage6_rate"),
        "stage6_by_reviewer_model": jira_stats.get("stage6_by_reviewer_model"),
        "schichten_completed": pm_stats["schichten_completed"],
        "cache_merged_schichten": pm_stats.get("cache_merged_schichten", 0),
        "schedule_timebox": pm_stats.get("timebox_summary"),
        "throughput": pm_stats["throughput"],
        "escapes": {
            "process_escape_bugs_count": jira_stats["process_escape_bugs_count"],
            "process_escape_bug_keys": jira_stats["process_escape_bug_keys"],
            "escaped_regressions_count": jira_stats.get("escaped_regressions_count"),
            "escaped_regression_bug_keys": jira_stats.get("escaped_regression_bug_keys", []),
            "escaped_regression_source_keys": jira_stats.get("escaped_regression_source_keys", []),
            "total_process_escapes_count": jira_stats.get("total_process_escapes_count"),
            "escaped_regressions_definition": (
                "In-window Bugs carrying 'Regression from ATT-xxxx' (Jira text or local analysis/ticket doc) "
                "or linked po-review-followup / Follow-up Bug escapes"
            ),
            "field_escape_bugs_count": jira_stats["field_escape_bugs_count"],
            "field_escape_bug_keys": jira_stats["field_escape_bug_keys"],
            "field_escape_definition": "Post-release Bugs carrying label 'field-escape' created within [window_start, window_end]",
            "po_review_bug_followups_count": (po_split or {}).get("accepted_with_bug_escape"),
            "po_review_bug_followup_parent_keys": jira_stats.get("po_review_bug_followup_parent_keys", []),
            "po_review_bug_followup_bug_keys": jira_stats.get("po_review_bug_followup_bug_keys", []),
            "po_review_bug_followups_definition": (
                "Pre-release tickets accepted in-window with a linked PO-Abnahme Bug follow-up "
                "(equals po_acceptance_split.accepted_with_bug_escape; distinct from post-release field_escape_bugs_count)"
            ),
        },
        "tiers": tiers,
        "tier_population_reconciliation": tier_population_reconciliation,
        "po_acceptance_split": po_split,
        "po_review_yield": po_review_yield,
        "continuous_po_reviews": continuous_po_reviews,
        "human_po_minutes": po_minutes,
        "po_session_status": po_session_status,
        "po_absence": po_absence,
        "open_po_deviations": open_po_deviations,
        "flakes": flake_summary,
        "verified_tst_ratchet": ratchet_summary,
        "post_hoc_claude_rereview_queue": rereview_queue_summary,
        "weekly_test_evidence": weekly_test_evidence,
        "advisory_health_signals": advisory_health,
        "population_query": population_query,
        "comparisons": comparisons,
    }


def _fmt(val, suffix=""):
    if val is None:
        return "n/a"
    return f"{val}{suffix}"


def _fmt_delta(val, suffix=""):
    if val is None:
        return "n/a"
    sign = "+" if val > 0 else ""
    return f"{sign}{val}{suffix}"


def _fmt_keys(keys):
    return ", ".join(f"`{k}`" for k in keys) if keys else "none"


def render_scorecard_markdown(card):
    """Render scorecard with Baseline vs. Current vs. Delta table for Wochen Review & Retro."""
    c = card["comparisons"]
    marker = f"[method-scorecard:{card['iso_week']}:{card['process_version']}]"
    g15 = card.get("gates_1_to_5") or {}
    per_gate = g15.get("per_gate") or {}
    is_gate3_only = bool(g15.get("gate_3_only")) or (
        (per_gate.get("gate_3") or {}).get("total_subtasks", 0) > 0
        and all((per_gate.get(gk) or {}).get("total_subtasks", 0) == 0 for gk in ("gate_1", "gate_2", "gate_4", "gate_5"))
    )
    gate_label = (
        "Gate 3 (`Tier A` Impl-Plan; Gates 1/2/4/5 retired) revision rate"
        if is_gate3_only
        else "Gates 1–5 revision rate"
    )
    git_sha_note = f" | Git SHA: `{card['git_ref']}`" if card.get("git_ref") else ""
    lines = [
        f"### Weekly Method Scorecard — {card['iso_week']} (`process_version: {card['process_version']}`)",
        f"Marker: `{marker}` | Window: `{card['window_start']}` .. `{card['window_end']}` | Baseline: `{card['baseline_iso_week']}`{git_sha_note}",
        "",
        "| Metric | Baseline (`KW47`) | Current | Delta |",
        "| :--- | ---: | ---: | ---: |",
        f"| Prod code lines added (`app/src/main/`) | {_fmt(c['production_code_share_percent']['baseline'], '%')} | {_fmt(c['production_code_share_percent']['current'], '%')} | {_fmt_delta(c['production_code_share_percent']['delta'], ' pp')} |",
        f"| Tests lines added | {_fmt(c['tests_share_percent']['baseline'], '%')} | {_fmt(c['tests_share_percent']['current'], '%')} | {_fmt_delta(c['tests_share_percent']['delta'], ' pp')} |",
        f"| Per-ticket docs lines added | {_fmt(c['per_ticket_docs_share_percent']['baseline'], '%')} | {_fmt(c['per_ticket_docs_share_percent']['current'], '%')} | {_fmt_delta(c['per_ticket_docs_share_percent']['delta'], ' pp')} |",
        f"| Living specs lines added | {_fmt(c['living_specs_share_percent']['baseline'], '%')} | {_fmt(c['living_specs_share_percent']['current'], '%')} | {_fmt_delta(c['living_specs_share_percent']['delta'], ' pp')} |",
        f"| Process tooling / other docs | {_fmt(c['process_tooling_share_percent']['baseline'], '%')} | {_fmt(c['process_tooling_share_percent']['current'], '%')} | {_fmt_delta(c['process_tooling_share_percent']['delta'], ' pp')} |",
        f"| Commits touching `app/src/main/` | {_fmt(c['commits_touching_prod_percent']['baseline'], '%')} | {_fmt(c['commits_touching_prod_percent']['current'], '%')} | {_fmt_delta(c['commits_touching_prod_percent']['delta'], ' pp')} |",
        f"| {gate_label} | {_fmt(c['gates_1_to_5_revision_rate_percent']['baseline'], '%')} | {_fmt(c['gates_1_to_5_revision_rate_percent']['current'], '%')} | {_fmt_delta(c['gates_1_to_5_revision_rate_percent']['delta'], ' pp')} |",
        f"| Stage 6 ticket bounce rate | {_fmt(c['stage_6_ticket_bounce_rate_percent']['baseline'], '%')} | {_fmt(c['stage_6_ticket_bounce_rate_percent']['current'], '%')} | {_fmt_delta(c['stage_6_ticket_bounce_rate_percent']['delta'], ' pp')} |",
        f"| Stage 6 second-vendor independence (`Tier A`) | {_fmt((c.get('independent_stage6_rate') or {}).get('baseline'), '%')} | {_fmt((c.get('independent_stage6_rate') or {}).get('current'), '%')} | {_fmt_delta((c.get('independent_stage6_rate') or {}).get('delta'), ' pp')} |",
        f"| `process-escape` bugs | {_fmt(c['process_escape_bugs_count']['baseline'])} | {_fmt(c['process_escape_bugs_count']['current'])} | {_fmt_delta(c['process_escape_bugs_count']['delta'])} |",
    ]
    esc_tbl = card.get("escapes") or {}
    if esc_tbl.get("escaped_regressions_count") is not None:
        lines.append(
            f"| Escaped regressions (`Regression from` / PO Bug follow-up) | n/a | "
            f"{esc_tbl['escaped_regressions_count']} (combined unique process escapes: "
            f"{esc_tbl.get('total_process_escapes_count', esc_tbl['escaped_regressions_count'])}) | n/a |"
        )
    lines.extend([
        f"| Completed tickets / SP | {_fmt(c['completed_tickets']['baseline'])} / {_fmt(c['completed_story_points']['baseline'])} | {_fmt(c['completed_tickets']['current'])} / {_fmt(c['completed_story_points']['current'])} | {_fmt_delta(c['completed_tickets']['delta'])} / {_fmt_delta(c['completed_story_points']['delta'])} |",
        f"| Mean wall min / ticket | {_fmt(c['mean_wall_minutes_per_ticket']['baseline'], ' min')} | {_fmt(c['mean_wall_minutes_per_ticket']['current'], ' min')} | {_fmt_delta(c['mean_wall_minutes_per_ticket']['delta'], ' min')} |",
        f"| Weekly PO Decision Session minutes (`po_sessions.jsonl`) | {_fmt(c['po_minutes_weekly']['baseline'], ' min')} | {_fmt(c['po_minutes_weekly']['current'], ' min')} | {_fmt_delta(c['po_minutes_weekly']['delta'], ' min')} |",
        "",
        "**Risk-Tier Mix**: " + ", ".join(
            f"`{t}`: {v['tickets']} tickets ({v['story_points']} SP)"
            for t, v in card["tiers"].items()
        ),
    ])
    pop_rec = card.get("tier_population_reconciliation") or {}
    if pop_rec and (pop_rec.get("jira_tier_updated_tickets", 0) > 0 or pop_rec.get("throughput_completed_tickets", 0) > 0):
        cohorts = pop_rec.get("cohort_breakdown") or {}
        cohort_parts = []
        if cohorts:
            cohort_parts = [
                f"in-window Schicht={cohorts.get('in_window_schicht', 0)}",
                f"prior-week updated={cohorts.get('prior_week_schicht_updated_in_window', 0)}",
            ]
            later_cnt = cohorts.get("later_schicht_updated_in_window", 0)
            if later_cnt:
                cohort_parts.append(f"later-week updated={later_cnt}")
            cohort_parts.append(f"non-Schicht/undated={cohorts.get('non_schicht_or_undated', 0)}")
        cohort_note = f"; cohorts: {', '.join(cohort_parts)}" if cohort_parts else ""
        lines.append(
            f"**Population Reconciliation (Tiers vs. Throughput)**: "
            f"Jira `Final Review (Human)`/`Erledigt` updated in-window = {pop_rec.get('jira_tier_updated_tickets', 0)} "
            f"({pop_rec.get('jira_tier_updated_sp', 0.0)} SP) vs. Schicht throughput = "
            f"{pop_rec.get('throughput_completed_tickets', 0)} ({pop_rec.get('throughput_completed_sp', 0.0)} SP) "
            f"[delta: {pop_rec.get('delta_tickets', 0):+d} tickets / {pop_rec.get('delta_sp', 0.0):+.1f} SP{cohort_note}]"
        )
    if is_gate3_only:
        g3 = per_gate.get("gate_3") or {}
        lines.append(
            f"**Gate Denominator Note**: Under Lean AAA v2 (`Rule 3.2`), Gates 1/2/4/5 prose subtasks are retired "
            f"(replaced by `auto_gate.py`); current revision rate reflects `Tier A` Gate 3 (`Impl-Plan`) only "
            f"({g3.get('revisions', 0)}/{g3.get('total_subtasks', 0)}), not directly comparable to the 5-gate `KW47` baseline."
        )
    meb = (card.get("effort_split") or {}).get("machine_evidence_bundles") or {}
    if meb.get("lines_added", 0) > 0:
        lines.append(
            f"**Machine Evidence Bundles (excluded from H1 denominator)**: "
            f"`docs/engineering/test_evidence/tickets/**`: {meb['lines_added']} lines added "
            f"({meb.get('share_of_all_lines_added_percent', 0.0)}% of raw repo lines)."
        )
    po_split = card.get("po_acceptance_split")
    if po_split:
        cov_str = ""
        if "with_po_comment" in po_split:
            cov_pct = _fmt(po_split.get("po_comment_coverage_percent"), "%")
            cov_str = f" | `po_comment_coverage`: {po_split['with_po_comment']}/{po_split['total_accepted']} ({cov_pct})"
        lines.append(
            f"**PO Acceptance Split**: `clean`: {po_split['clean_accepted']} | "
            f"`with_refinement`: {po_split['accepted_with_refinement']} | "
            f"`with_po_bug_followup` (`accepted_with_bug_escape`, pre-release PO Abnahme): {po_split['accepted_with_bug_escape']} "
            f"(total accepted: {po_split['total_accepted']}{cov_str})"
        )
    po_yield = card.get("po_review_yield")
    if isinstance(po_yield, dict):
        fu = po_yield.get("direct_followups") or {}
        bf = po_yield.get("beifang") or {}
        rej = po_yield.get("outright_rejections") or {}
        lines.append(
            f"**PO Review Yield (Follow-Ups, Beifang & Rejections)**: "
            f"Direct `po-review-followup`={fu.get('total', 0)} "
            f"[`Bug`: {fu.get('bugs_count', 0)} ({_fmt_keys(fu.get('bug_keys'))}), "
            f"`Verbesserung`/`Feature`: {fu.get('refinements_count', 0)} ({_fmt_keys(fu.get('refinement_keys'))}); "
            f"parents: `with_refinement`={fu.get('with_refinement_parents_count', 0)}, "
            f"`with_po_bug_followup`={fu.get('with_po_bug_followup_parents_count', 0)}] | "
            f"`Beifang` (`review-beifang` / link `10039`, excluded from single-ticket escape buckets & REQ/TST auto-revert)={bf.get('total', 0)} "
            f"[`Bug`: {bf.get('bugs_count', 0)} ({_fmt_keys(bf.get('bug_keys'))}), "
            f"`Verbesserung`/`Feature`: {bf.get('refinements_count', 0)} ({_fmt_keys(bf.get('refinement_keys'))})] | "
            f"Outright Rejections={rej.get('count', 0)} ({_fmt_keys(rej.get('issue_keys'))})"
        )
    cont_po = card.get("continuous_po_reviews") or {}
    sess_min_str = _fmt(card.get("human_po_minutes"), " min")
    rev_cnt = cont_po.get("individually_reviewed_tickets_count")
    if rev_cnt is not None:
        cont_detail = (
            f"{rev_cnt} individually PO-reviewed/commented ticket(s) in-window "
            f"({cont_po.get('accepted_with_po_comment_count', 0)} accepted, "
            f"{cont_po.get('non_accepted_with_po_comment_count', 0)} deferred/rejected/in-flight)"
        )
    else:
        cont_detail = "n/a (Jira query skipped)"
    lines.append(
        f"**PO Effort & Continuous Review Cadence Note**: "
        f"`Weekly PO Decision Session minutes` (`po_sessions.jsonl`: {sess_min_str}) measures only the weekly "
        f"baseline decision session; it excludes continuous individual per-ticket PO reviews conducted across the week "
        f"({cont_detail})."
    )
    esc = card.get("escapes") or {}
    if esc and (esc.get("field_escape_bugs_count") is not None or esc.get("escaped_regressions_count") is not None):
        reg_part = ""
        if esc.get("escaped_regressions_count") is not None:
            reg_part = (
                f" | `escaped-regressions`: {_fmt(esc.get('escaped_regressions_count'))} "
                f"(combined unique process escapes: {_fmt(esc.get('total_process_escapes_count'))})"
            )
        lines.append(
            f"**Escape Reconciliation**: `process-escape`: {_fmt(esc.get('process_escape_bugs_count'))}"
            f"{reg_part} | "
            f"`field-escape` (post-release): {_fmt(esc.get('field_escape_bugs_count'))} | "
            f"`po_review_bug_followups` (pre-release PO Abnahme): {_fmt(esc.get('po_review_bug_followups_count'))}"
        )
    prov = (card.get("stage_6_cold_review") or {}).get("provenance")
    if prov:
        by_reason = prov.get("tier_a_fallback_by_reason") or {}
        reason_str = ""
        if prov.get("tier_a_fallback", 0) > 0 and by_reason:
            reason_str = (
                f" | `fallback_reasons`: quota={by_reason.get('claude_quota_exhausted', 0)}, "
                f"outage={by_reason.get('anthropic_upstream_outage', 0)}, "
                f"other={by_reason.get('unsanctioned_other', 0)}"
            )
        cb_hits = int(prov.get("circuit_breaker_probe_reuse_count", 0) or 0)
        cb_str = f" | `circuit_breaker_<=60m`: {cb_hits}" if cb_hits > 0 else ""
        dp_rows = int(prov.get("dual_probe_rows_count", 0) or 0)
        dp_ver = int(prov.get("dual_probe_verified_count", 0) or 0)
        dp_leg = int(prov.get("single_probe_legacy_count", 0) or 0)
        dp_str = f" | `dual_probes`: {dp_ver}/{dp_rows}" if dp_rows > 0 else ""
        if dp_leg > 0:
            dp_str += f" (`legacy_single`: {dp_leg})"
        lines.append(
            f"**Stage 6 Provenance (`Tier A`)**: `independent_stage6_rate`: {_fmt(prov.get('independent_stage6_rate'), '%')} "
            f"({prov.get('tier_a_independent', 0)}/{prov.get('tier_a_total', 0)}) | "
            f"`fallback`: {prov.get('tier_a_fallback', 0)} (with `quota_probe`: {prov.get('tier_a_fallback_with_quota_probe', 0)}){reason_str}{cb_str}{dp_str} | "
            f"`verified_plan_model`: {prov.get('tier_a_verified_plan_model', 0)}/{prov.get('tier_a_total', 0)}"
        )
        dp_fail_cnt = int(prov.get("dual_probe_verification_failure_count", 0) or 0)
        if dp_fail_cnt > 0:
            dp_fail_keys = ", ".join(
                f"`{f['ticket']}` ({f['reason']})" for f in (prov.get("dual_probe_verification_failures") or [])[:5]
            )
            lines.append(
                f"⚠️ **Stage 6 Dual-Probe Verification Failure (`Q51-02`)**: "
                f"{dp_fail_cnt} outage row(s) failed Sonnet/Opus metadata checks ({dp_fail_keys})."
            )
        outage_cnt = int(by_reason.get("anthropic_upstream_outage", prov.get("tier_a_outage_fallbacks", 0)) or 0)
        other_cnt = int(by_reason.get("unsanctioned_other", 0) or 0)
        if outage_cnt > 0 or other_cnt > 0:
            lines.append(
                f"⚠️ **Stage 6 Second-Vendor Fallback Deviation (PO Visibility)**: "
                f"`anthropic_upstream_outage`={outage_cnt}, `unsanctioned_other`={other_cnt} "
                f"(track in `docs/engineering/qa_audits/post_hoc_claude_rereview_queue.md`)."
            )
        if prov.get("stale_probe_reuse_count", 0) > 0:
            reused_str = ", ".join(f"`{pid}`" for pid in (prov.get("reused_probe_ids") or [])[:5])
            lines.append(
                f"⚠️ **Stage 6 Stale Probe Reuse Detected (`ATT-10105` / S-01)**: "
                f"{prov.get('stale_probe_reuse_count')} probe ID(s) reused across multiple `tier-a` tickets ({reused_str})."
            )
        missing_q_cnt = int(prov.get("missing_from_rereview_queue_count") or 0)
        if missing_q_cnt > 0:
            missing_q_keys = ", ".join(
                f"`{k}`" for k in (prov.get("missing_from_rereview_queue_keys") or [])[:10]
            )
            suffix = f" (+{missing_q_cnt - 10} more)" if missing_q_cnt > 10 else ""
            lines.append(
                f"⚠️ **Stage 6 Re-Review Queue Cross-Check Violation (`ATT-10501` / `Q50-01`)**: "
                f"{missing_q_cnt} `tier-a` `independent=false` ticket(s) missing from "
                f"`post_hoc_claude_rereview_queue.md` ({missing_q_keys}{suffix})."
            )
    by_model = card.get("stage6_by_reviewer_model")
    if by_model is None and prov:
        by_model = prov.get("stage6_by_reviewer_model")
    if isinstance(by_model, dict) and by_model:
        model_order = {
            "MODEL_PLACEHOLDER_M530": 0,
            "MODEL_PLACEHOLDER_M562": 1,
            "MODEL_PLACEHOLDER_M532": 2,
            "MODEL_PLACEHOLDER_M405": 3,
            "MODEL_PLACEHOLDER_M402": 4,
        }
        ordered_models = sorted(by_model.keys(), key=lambda k: (model_order.get(k, 99), k))
        lines.extend([
            "",
            "**Stage 6 by Reviewer Model (`stage6_by_reviewer_model`)**:",
            "",
            "| Reviewer Model | Evaluated | Bounced | Bounce Rate | Accepted Clean | Accepted w/ Bug Escape |",
            "| :--- | ---: | ---: | ---: | ---: | ---: |",
        ])
        for m_key in ordered_models:
            mb = by_model[m_key] or {}
            lines.append(
                f"| `{m_key}` | {mb.get('evaluated_tickets', 0)} | {mb.get('bounced_tickets', 0)} | "
                f"{_fmt(mb.get('bounce_rate_percent'), '%')} | {mb.get('accepted_clean', 0)} | "
                f"{mb.get('accepted_with_bug_escape', 0)} |"
            )
    rereview_q = card.get("post_hoc_claude_rereview_queue")
    if rereview_q and rereview_q.get("total", 0) > 0:
        p0_keys = ", ".join(rereview_q.get("p0_pending_keys") or []) or "none"
        catch_rate = rereview_q.get("claude_defect_catch_rate_percent")
        catch_str = (
            f"{catch_rate}% ({rereview_q.get('defects_caught_tickets', 0)}/{rereview_q.get('completed_audited', 0)}; "
            f"{rereview_q.get('defects_caught_total', 0)} defect(s))"
            if catch_rate is not None
            else "n/a (0 completed)"
        )
        comp_pct = _fmt(rereview_q.get("completion_rate_percent"), "%")
        lines.append(
            f"**Post-Hoc Claude Re-Review Queue (`{rereview_q.get('path')}`)**: "
            f"{rereview_q.get('pending', 0)}/{rereview_q.get('total', 0)} pending "
            f"(`P0`: {rereview_q.get('p0_pending', 0)} [{p0_keys}], "
            f"`completed`: {rereview_q.get('completed', 0)}/{rereview_q.get('total', 0)} ({comp_pct}), "
            f"`claude_defect_catch_rate`: {catch_str})"
        )
    po_sess_status = card.get("po_session_status")
    open_po_devs = card.get("open_po_deviations") or []
    cont_po_meta = card.get("continuous_po_reviews") or {}
    if po_sess_status in ("NOT_PERFORMED", "NOT PERFORMED", "SKIPPED"):
        lines.append(
            f"⚠️ **OPEN DEVIATION — Weekly PO Session ({card['iso_week']})**: `{po_sess_status}` "
            f"(PO session not performed — no synthetic approval)."
        )
    elif po_sess_status == "APPROVED":
        lines.append(f"**Weekly PO Session ({card['iso_week']})**: `APPROVED`")
    elif po_sess_status == "ASYNC_ACTIVE":
        acc_cnt = int(cont_po_meta.get("accepted_with_po_comment_count") or 0)
        lines.append(
            f"**Weekly PO Oversight ({card['iso_week']})**: `ASYNC_ACTIVE` — active `SUP.10` oversight via "
            f"continuous async Jira PO acceptance ({acc_cnt} accepted with PO comment; standalone weekly meeting not required — `ATT-10665`)."
        )
    elif po_sess_status == "PLANNED_ABSENCE":
        abs_info = card.get("po_absence") or {}
        rng = f"`{abs_info.get('start_date', '?')}..{abs_info.get('end_date', '?')}`" if abs_info else "`PO_AWAY`"
        note_s = f": {abs_info['note']}" if abs_info.get("note") else ""
        lines.append(
            f"**Weekly PO Oversight ({card['iso_week']})**: `PLANNED_ABSENCE` (PO away {rng}{note_s} — "
            f"zero synthetic approval, zero deviation — `ATT-10665`)."
        )
    if open_po_devs:
        dev_str = ", ".join(f"{d.get('iso_week')} ({d.get('status')})" for d in open_po_devs)
        lines.append(f"⚠️ **Open PO Review Deviations (`po_sessions.jsonl`)**: {dev_str}")
    flakes = card.get("flakes") or {}
    if flakes.get("total_events", 0) > 0 or flakes.get("weekly_events", 0) > 0 or flakes.get("repeat_offenders"):
        repeats = flakes.get("repeat_offenders") or []
        if repeats:
            rep_str = ", ".join(
                f"`{r['test_id']}` ({r['occurrences']}x, {r['root_cause_status']}, {', '.join(r.get('tickets') or [])})"
                for r in repeats[:5]
            )
        else:
            rep_str = "none"
        lines.append(
            f"**Flake Register (`flake_register.jsonl`)**: `weekly_events`: {flakes.get('weekly_events', 0)} "
            f"(`total`: {flakes.get('total_events', 0)}, `open`: {flakes.get('open_events', 0)}) | "
            f"**Repeat Offenders (`>=2`)**: {rep_str}"
        )
    ratchet = card.get("verified_tst_ratchet")
    if ratchet:
        top_doms = ", ".join(
            f"`{d['domain']}`: {d['remaining']}"
            for d in (ratchet.get("top_domains") or [])[:5]
        )
        lines.append(
            f"**Legacy `[Verified]` TST Ratchet (`verified_tst_ratchet_baseline.json`)**: "
            f"{ratchet.get('live_legacy_count', 0)}/{ratchet.get('initial_legacy_count', 0)} remaining "
            f"(-{ratchet.get('burned_down_since_initial', 0)} / {ratchet.get('burned_down_pct', 0.0):.1f}% burned down; "
            f"{ratchet.get('doc_lint_only_count', 0)} doc-lint-only)"
            + (f" | Top domains: {top_doms}" if top_doms else "")
        )
    wte = card.get("weekly_test_evidence")
    if wte:
        fr_note = (
            f"; {wte.get('first_run_failures', 0)} first-run failure(s) reconciled"
            if wte.get("is_reconciled")
            else ""
        )
        drift = wte.get("drift_since_baseline") or {}
        drift_note = ""
        if drift.get("available"):
            drift_note = (
                f" | Drift: `{drift.get('app_src_main_changed_count', 0)}` main / "
                f"`{drift.get('app_src_test_changed_count', 0)}` test"
            )
        py_tot = int(wte.get("python_total_tests") or 0)
        and_tot = int(wte.get("android_total_tests") or 0)
        if py_tot > 0:
            split_note = f" [{and_tot:,} Android + {py_tot:,} Python]"
        else:
            split_note = ""
        fail_reasons = []
        if wte.get("overall_result") == WEEKLY_VERDICT_FAIL:
            le = _safe_nonneg_int(wte.get("lint_errors"))
            if str(wte.get("lint_status") or "").upper() == WEEKLY_VERDICT_FAIL or le > 0:
                fail_reasons.append(f"lint FAIL ({le} error(s))" if le > 0 else "lint FAIL")
            inst_f = _safe_nonneg_int(wte.get("instrumented_failures"))
            if inst_f > 0:
                fail_reasons.append(f"{inst_f} instrumented failure(s)")
            elif str(wte.get("instrumented_status") or "").upper() == WEEKLY_VERDICT_FAIL:
                fail_reasons.append("instrumented FAIL")
            if str(wte.get("critical_floors_status") or "").upper() == WEEKLY_VERDICT_FAIL:
                fail_reasons.append("critical floors FAIL")
        fail_note = f"; {', '.join(fail_reasons)}" if fail_reasons else ""
        lines.append(
            f"**Weekly Test Suite (`{wte.get('target')}`)**: `{wte.get('overall_result')}` "
            f"({wte.get('passed_tests', 0):,}/{wte.get('total_tests', 0):,} passed{split_note}{fr_note}{fail_note}){drift_note}"
        )
    pop_q = card.get("population_query")
    if isinstance(pop_q, dict) and pop_q:
        s6_pq = pop_q.get("independent_stage6_rate") or {}
        snap_ts = card.get("recorded_at") or "n/a"
        lines.append(
            f"**KPI Population & Snapshot (`population_query`)**: Snapshot `{snap_ts}` | "
            f"Window `[{pop_q.get('window_start')}, {pop_q.get('window_end')}]` (`updated < {pop_q.get('window_end_exclusive')}`) | "
            f"`independent_stage6_rate` (`Tier A`): `{s6_pq.get('population_query', 'n/a')}` "
            f"(`{s6_pq.get('window_semantics', 'updated_in_iso_week_point_in_time_snapshot')}`)"
        )
    adv = card.get("advisory_health_signals") or evaluate_advisory_efficiency_signals(
        card.get("commits"), card.get("gates_1_to_5")
    )
    adv_warnings = adv.get("warnings") or []
    if adv_warnings:
        for w in adv_warnings:
            lines.append(f"⚠️ **{w}**")
    elif adv.get("commit_prod_percent") is not None or adv.get("gate3_revision_rate_percent") is not None:
        lines.append(
            f"**Advisory Efficiency Health (Non-Blocking)**: `CommitProd%`={_fmt(adv.get('commit_prod_percent'), '%')} "
            f"(target >= {ADVISORY_COMMIT_PROD_MIN_PERCENT}%) | "
            f"`Gate 3 revision rate`={_fmt(adv.get('gate3_revision_rate_percent'), '%')} "
            f"(target < {ADVISORY_GATE3_MAX_REVISION_RATE_PERCENT}%)"
        )
    return "\n".join(lines)


def persist_scorecard_jsonl(card, jsonl_path=DEFAULT_SCORECARD_JSONL):
    """Idempotently upsert scorecard record by (iso_week, process_version) in JSONL."""
    os.makedirs(os.path.dirname(jsonl_path), exist_ok=True)
    existing = []
    if os.path.isfile(jsonl_path):
        with open(jsonl_path, "r", encoding="utf-8") as f:
            for line in f:
                line = line.strip()
                if line:
                    existing.append(json.loads(line))
    key = (card["iso_week"], card["process_version"])
    existing_match = next((r for r in existing if (r.get("iso_week"), r.get("process_version")) == key), None)
    if existing_match is not None:
        old_cmp = {k: v for k, v in existing_match.items() if k != "recorded_at"}
        new_cmp = {k: v for k, v in card.items() if k != "recorded_at"}
        if old_cmp == new_cmp:
            return jsonl_path
    updated = [r for r in existing if (r.get("iso_week"), r.get("process_version")) != key]
    updated.append(card)
    updated.sort(key=lambda r: (r.get("iso_week", ""), r.get("process_version", "")))
    with open(jsonl_path, "w", encoding="utf-8") as f:
        for rec in updated:
            f.write(json.dumps(rec, sort_keys=True) + "\n")
    return jsonl_path


def post_scorecard_to_weekly_retro(card, role="coordinator"):
    """
    Post rendered scorecard to the rolling Wochen Review & Retro ticket, or update the existing
    scorecard comment in place when the rendered markdown has changed (skipping only if identical).
    """
    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import jira_util

    weekly_key = jira_util.ensure_weekly_retro_ticket(role=role, target_week=card.get("iso_week"))
    marker = f"[method-scorecard:{card['iso_week']}:{card['process_version']}]"
    md = render_scorecard_markdown(card)
    existing = jira_util.find_weekly_rollup_comment(weekly_key, marker, role=role)
    if existing is not None:
        existing_text = (existing.get("text") or "").strip()
        expected_full = f"{jira_util.get_comment_prefix(role)}{md}".strip()
        if existing_text == expected_full or existing_text == md.strip():
            print(f"Method scorecard {marker} on {weekly_key} is up to date; skipping duplicate.")
            return weekly_key, False
        comment_id = existing.get("id")
        if comment_id:
            try:
                jira_util.update_comment(weekly_key, comment_id, md, role=role)
                print(f"Updated method scorecard {marker} in place on {weekly_key} (comment {comment_id}).")
                return weekly_key, True
            except Exception as exc:
                print(
                    f"Warning: Could not update comment {comment_id} on {weekly_key} as {role} ({exc}); posting new comment.",
                    file=sys.stderr,
                )
    jira_util.add_comment(weekly_key, md, role=role)
    print(f"Posted method scorecard {marker} to {weekly_key}.")
    return weekly_key, True


# ---------------------------------------------------------------------------
# V5.0.0 Release Burn-Up & Graphical Gantt Roadmap (ATT-9524 / Finding C-10)
# ---------------------------------------------------------------------------

def _get_active_or_future_sprint(fields):
    """Return the active sprint (if any), else the latest future sprint, else None."""
    sprints = (fields or {}).get("customfield_10020") or []
    active = [s for s in sprints if isinstance(s, dict) and s.get("state") == "active"]
    if active:
        return active[-1]
    future = [s for s in sprints if isinstance(s, dict) and s.get("state") == "future"]
    if future:
        return future[-1]
    return None


def _is_release_marker_summary(summary):
    return bool(RELEASE_MARKER_RE.match((summary or "").strip()))


def _is_separator_summary(summary):
    return bool(SEPARATOR_MARKER_RE.match((summary or "").strip()))


def parse_release_markers(open_issues):
    """Return ordered list of '-- Release VX.Y --' marker metadata from rank-ordered open issues."""
    markers = []
    for idx, issue in enumerate(open_issues or []):
        summary = ((issue.get("fields") or {}).get("summary") or "").strip()
        m = RELEASE_MARKER_RE.match(summary)
        if m:
            markers.append({
                "index": idx,
                "key": issue.get("key", ""),
                "version": m.group(1),
                "summary": summary,
            })
    return markers


def compute_velocity_summary(process_metrics_path=DEFAULT_PROCESS_METRICS_PATH):
    """Compute rolling Schicht & weekly throughput velocity from process_metrics.jsonl."""
    records = []
    if process_metrics_path and os.path.isfile(process_metrics_path):
        with open(process_metrics_path, "r", encoding="utf-8") as f:
            for line in f:
                line = line.strip()
                if not line:
                    continue
                try:
                    records.append(json.loads(line))
                except json.JSONDecodeError:
                    continue

    aaa_v2 = [r for r in records if r.get("process_version") == "aaa-v2"]
    sample_all = aaa_v2 if aaa_v2 else records
    n_v2 = len(sample_all)
    v2_tkts = sum(int((r.get("throughput") or {}).get("completed_tickets", 0) or 0) for r in sample_all)
    v2_sp = sum(float((r.get("throughput") or {}).get("completed_story_points", 0.0) or 0.0) for r in sample_all)

    last_21 = records[-21:] if records else []
    l21_tkts = sum(int((r.get("throughput") or {}).get("completed_tickets", 0) or 0) for r in last_21)
    l21_sp = sum(float((r.get("throughput") or {}).get("completed_story_points", 0.0) or 0.0) for r in last_21)

    return {
        "aaa_v2_schichten": n_v2,
        "mean_tickets_per_schicht": round(v2_tkts / n_v2, 2) if n_v2 > 0 else 0.0,
        "mean_sp_per_schicht": round(v2_sp / n_v2, 2) if n_v2 > 0 else 0.0,
        "last_21_schichten_count": len(last_21),
        "last_21_tickets": l21_tkts,
        "last_21_sp": round(l21_sp, 1),
        "weekly_tickets_rate": round(21.0 * v2_tkts / n_v2, 1) if n_v2 > 0 else 0.0,
        "weekly_sp_rate": round(21.0 * v2_sp / n_v2, 1) if n_v2 > 0 else 0.0,
    }


def parse_release_scope_from_issues(
    open_issues,
    accepted_v5_issues,
    target_version="V5.0.0",
    target_release_date=None,
    target_date_source="release_plan_baseline",
    as_of_date=None,
    velocity=None,
):
    """
    Pure offline parser computing authoritative V5.0.0 In-Scope vs Out-of-Scope release burn-up metrics
    from rank-ordered open issues (using '-- Release VX.Y --' markers) and accepted V5.0.0 issues.
    """
    as_of = as_of_date or dt.date.today()
    if isinstance(as_of, str):
        as_of = dt.date.fromisoformat(as_of)
    iso_week = current_iso_week(as_of)
    resolved_target = target_release_date or DEFAULT_V5_TARGET_RELEASE_DATE

    markers = parse_release_markers(open_issues)
    v50_marker = next((m for m in markers if m["version"].startswith("5.0")), None)
    v51_marker = next((m for m in markers if m["version"].startswith("5.1")), None)
    v50_idx = v50_marker["index"] if v50_marker else None
    v51_idx = v51_marker["index"] if v51_marker else None

    queues = {
        "active_sprint": {"label": "Active Schicht", "tickets": 0, "estimated": 0, "sp": 0.0},
        "approved_queue": {"label": "PO Approved (447)", "tickets": 0, "estimated": 0, "sp": 0.0},
        "backlog_above_marker": {"label": "Backlog > V5.0.0", "tickets": 0, "estimated": 0, "sp": 0.0},
        "po_acceptance": {"label": "PO Abnahme (453)", "tickets": 0, "estimated": 0, "sp": 0.0},
        "po_systemtest": {"label": "PO Systemtest (454)", "tickets": 0, "estimated": 0, "sp": 0.0},
    }
    deferred = {
        "v5_1": {"label": "V5.1", "tickets": 0, "estimated": 0, "sp": 0.0},
        "v5_2_plus": {"label": "V5.2–V6.0+", "tickets": 0, "estimated": 0, "sp": 0.0},
    }

    def _add_bucket(bucket, sp_raw):
        bucket["tickets"] += 1
        if sp_raw is not None:
            bucket["estimated"] += 1
            bucket["sp"] = round(bucket["sp"] + float(sp_raw), 1)

    for idx, issue in enumerate(open_issues or []):
        if _is_excluded_scorecard_issue(issue):
            continue
        fields = issue.get("fields") or {}
        summary = (fields.get("summary") or "").strip()
        if _is_release_marker_summary(summary) or _is_separator_summary(summary):
            continue
        sp_raw = fields.get("customfield_10016")
        sp_obj = _get_active_or_future_sprint(fields)
        if sp_obj is not None:
            sid = sp_obj.get("id")
            if sp_obj.get("state") == "active":
                _add_bucket(queues["active_sprint"], sp_raw)
            elif sid == PO_APPROVED_SPRINT_ID:
                _add_bucket(queues["approved_queue"], sp_raw)
            elif sid == PO_ACCEPTANCE_SPRINT_ID:
                _add_bucket(queues["po_acceptance"], sp_raw)
            elif sid == PO_SYSTEMTEST_SPRINT_ID:
                _add_bucket(queues["po_systemtest"], sp_raw)
            else:
                # Other future sprint: classify by marker position
                if v50_idx is None or idx < v50_idx:
                    _add_bucket(queues["backlog_above_marker"], sp_raw)
                elif v51_idx is not None and idx < v51_idx:
                    _add_bucket(deferred["v5_1"], sp_raw)
                else:
                    _add_bucket(deferred["v5_2_plus"], sp_raw)
        else:
            if v50_idx is None or idx < v50_idx:
                _add_bucket(queues["backlog_above_marker"], sp_raw)
            elif v51_idx is not None and idx < v51_idx:
                _add_bucket(deferred["v5_1"], sp_raw)
            else:
                _add_bucket(deferred["v5_2_plus"], sp_raw)

    # Completed V5.0.0 work items grouped by ISO week
    completed_tickets = 0
    completed_sp = 0.0
    by_week = {}
    for issue in (accepted_v5_issues or []):
        if _is_excluded_scorecard_issue(issue):
            continue
        fields = issue.get("fields") or {}
        sp_val = float(fields.get("customfield_10016") or 0.0)
        completed_tickets += 1
        completed_sp = round(completed_sp + sp_val, 1)
        dstr = str(fields.get("resolutiondate") or fields.get("updated") or "")[:10]
        if len(dstr) == 10:
            try:
                d = dt.date.fromisoformat(dstr)
                wk = current_iso_week(d)
                entry = by_week.setdefault(wk, {"added_tickets": 0, "added_sp": 0.0})
                entry["added_tickets"] += 1
                entry["added_sp"] = round(entry["added_sp"] + sp_val, 1)
            except ValueError:
                pass

    weekly_history = []
    cum_t, cum_sp = 0, 0.0
    for wk in sorted(by_week):
        cum_t += by_week[wk]["added_tickets"]
        cum_sp = round(cum_sp + by_week[wk]["added_sp"], 1)
        weekly_history.append({
            "iso_week": wk,
            "added_tickets": by_week[wk]["added_tickets"],
            "added_sp": by_week[wk]["added_sp"],
            "cumulative_tickets": cum_t,
            "cumulative_sp": cum_sp,
        })

    rem_eng_tickets = (
        queues["active_sprint"]["tickets"]
        + queues["approved_queue"]["tickets"]
        + queues["backlog_above_marker"]["tickets"]
    )
    rem_eng_sp = round(
        queues["active_sprint"]["sp"]
        + queues["approved_queue"]["sp"]
        + queues["backlog_above_marker"]["sp"],
        1,
    )
    rem_po_tickets = queues["po_acceptance"]["tickets"] + queues["po_systemtest"]["tickets"]
    rem_po_sp = round(queues["po_acceptance"]["sp"] + queues["po_systemtest"]["sp"], 1)
    remaining_tickets = rem_eng_tickets + rem_po_tickets
    remaining_sp = round(rem_eng_sp + rem_po_sp, 1)

    total_tickets = completed_tickets + remaining_tickets
    total_sp = round(completed_sp + remaining_sp, 1)
    pct_tickets = round(100.0 * completed_tickets / total_tickets, 1) if total_tickets > 0 else 0.0
    pct_sp = round(100.0 * completed_sp / total_sp, 1) if total_sp > 0 else 0.0

    deferred_total_tickets = deferred["v5_1"]["tickets"] + deferred["v5_2_plus"]["tickets"]
    deferred_total_sp = round(deferred["v5_1"]["sp"] + deferred["v5_2_plus"]["sp"], 1)

    return {
        "target_version": target_version,
        "target_release_date": resolved_target,
        "target_date_source": target_date_source,
        "as_of_date": as_of.isoformat(),
        "iso_week": iso_week,
        "markers": markers,
        "v5_marker": v50_marker,
        "v51_marker": v51_marker,
        "completed": {"tickets": completed_tickets, "sp": completed_sp},
        "remaining": {
            "tickets": remaining_tickets,
            "sp": remaining_sp,
            "engineering_tickets": rem_eng_tickets,
            "engineering_sp": rem_eng_sp,
            "po_and_systemtest_tickets": rem_po_tickets,
            "po_and_systemtest_sp": rem_po_sp,
            "queues": queues,
        },
        "total_scope": {"tickets": total_tickets, "sp": total_sp},
        "progress": {"tickets_percent": pct_tickets, "sp_percent": pct_sp},
        "deferred": {
            "total_tickets": deferred_total_tickets,
            "total_sp": deferred_total_sp,
            "buckets": deferred,
        },
        "weekly_history": weekly_history,
        "velocity": velocity or compute_velocity_summary(None),
    }


def collect_v5_release_burnup(
    repo_root=REPO_ROOT,
    process_metrics_path=None,
    role="coordinator",
    as_of_date=None,
):
    """Query Jira live for V5.0.0 version releaseDate, accepted V5.0.0 scope, and rank-ordered open backlog."""
    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import jira_util

    config = jira_util.get_config()
    base = config["JIRA_URL"].rstrip("/")
    versions = jira_util.jira_request(f"{base}/rest/api/3/project/ATT/versions", role=role) or []
    v5_obj = next((v for v in versions if v.get("name") == "V5.0.0"), None)
    jira_release_date = (v5_obj or {}).get("releaseDate")
    target_date = jira_release_date or DEFAULT_V5_TARGET_RELEASE_DATE
    date_source = "jira" if jira_release_date else "release_plan_baseline"

    open_jql = (
        "project = ATT AND issuetype not in subTaskIssueTypes() "
        "AND issuetype != Epic AND status != Erledigt ORDER BY rank ASC"
    )
    open_issues = jira_util.paged_jql_search(
        open_jql,
        ["summary", "status", "issuetype", "labels", "customfield_10016", "customfield_10020"],
        role=role,
        config=config,
    )
    done_jql = (
        'project = ATT AND fixVersion = "V5.0.0" '
        "AND issuetype not in subTaskIssueTypes() AND issuetype != Epic AND status = Erledigt"
    )
    done_issues = jira_util.paged_jql_search(
        done_jql,
        ["summary", "status", "issuetype", "labels", "customfield_10016", "resolutiondate", "updated"],
        role=role,
        config=config,
    )
    pm_path = process_metrics_path or os.path.join(repo_root, "docs", "engineering", "metrics", "process_metrics.jsonl")
    velocity = compute_velocity_summary(pm_path)
    return parse_release_scope_from_issues(
        open_issues=open_issues,
        accepted_v5_issues=done_issues,
        target_version="V5.0.0",
        target_release_date=target_date,
        target_date_source=date_source,
        as_of_date=as_of_date,
        velocity=velocity,
    )


def render_v5_burnup_markdown(burnup_data, iso_week=None):
    """Render concise V5.0.0 release burn-up Markdown for Wochen Review & Retro."""
    wk = iso_week or burnup_data.get("iso_week") or current_iso_week()
    marker = f"[v5-release-burnup:{wk}]"
    comp = burnup_data["completed"]
    rem = burnup_data["remaining"]
    tot = burnup_data["total_scope"]
    prog = burnup_data["progress"]
    queues = rem["queues"]
    defr = burnup_data["deferred"]
    vel = burnup_data.get("velocity") or {}
    v5_m = burnup_data.get("v5_marker") or {}
    cut_label = f"{v5_m.get('key', 'ATT-5314')} ({v5_m.get('summary', '-- Release V5.0.0 --')})"
    date_note = (
        "Jira `V5.0.0.releaseDate`"
        if burnup_data.get("target_date_source") == "jira"
        else "`docs/management/release_plan.md` (pending PO Jira admin entry)"
    )

    lines = [
        f"### V5.0.0 Release Burn-Up & Roadmap Status — {wk}",
        f"Marker: `{marker}` | As of: `{burnup_data['as_of_date']}` | Target Release: **`{burnup_data['target_release_date']}`** ({date_note}) | Cut-Line: `{cut_label}`",
        "",
        "| Scope Bucket | Tickets | Story Points (SP) | Notes |",
        "| :--- | ---: | ---: | :--- |",
        f"| **Completed (`Erledigt`, `fixVersion = V5.0.0`)** | **{comp['tickets']}** | **{comp['sp']:.1f}** | **{prog['tickets_percent']}% tickets / {prog['sp_percent']}% SP** |",
        f"| Active Schicht (in-flight) | {queues['active_sprint']['tickets']} | {queues['active_sprint']['sp']:.1f} | Current execution lane WIP |",
        f"| `Vom PO Freigegeben` (`447`) | {queues['approved_queue']['tickets']} | {queues['approved_queue']['sp']:.1f} | PO-approved execution queue |",
        f"| Backlog above `-- Release V5.0.0 --` | {queues['backlog_above_marker']['tickets']} | {queues['backlog_above_marker']['sp']:.1f} | Remaining V5.0.0 backlog items |",
        f"| `Bereit für PO Abnahme` (`453`) | {queues['po_acceptance']['tickets']} | {queues['po_acceptance']['sp']:.1f} | PO review & release-prep tasks |",
        f"| `Bereit für PO Systemtest` (`454`) | {queues['po_systemtest']['tickets']} | {queues['po_systemtest']['sp']:.1f} | M4 Pixel 10 `SYS.5` (`SYS-VRF-001`..`008`) |",
        f"| **Total Remaining `V5.0.0` Scope** | **{rem['tickets']}** | **{rem['sp']:.1f}** | `{rem['engineering_tickets']}` Eng (`{rem['engineering_sp']:.1f}` SP) + `{rem['po_and_systemtest_tickets']}` PO/SYS.5 |",
        f"| **Total `V5.0.0` Scope (Done + Open)** | **{tot['tickets']}** | **{tot['sp']:.1f}** | Authoritative V5.0.0 release ceiling |",
        f"| *Deferred Out-of-Scope (`V5.1` / `V5.2+`)* | *{defr['total_tickets']}* | *{defr['total_sp']:.1f}* | `V5.1`: {defr['buckets']['v5_1']['tickets']} tkts ({defr['buckets']['v5_1']['sp']:.1f} SP) · `V5.2+`: {defr['buckets']['v5_2_plus']['tickets']} tkts ({defr['buckets']['v5_2_plus']['sp']:.1f} SP) |",
        "",
        f"**Milestones**: `M1` Feature Freeze (`2026-11-29`, Done) -> `M2` Stabilization (`2026-11-30..12-13`, KW49–KW50) -> `M3` `5.0.0-beta.2026-12-13` (`2026-12-13`) -> `M4` Pixel 10 `SYS.5` (`2026-12-14..12-27`, KW51–KW52) -> `M5` Target Release (`{burnup_data['target_release_date']}`).",
        f"**Rolling Velocity (`aaa-v2`)**: Last {vel.get('last_21_schichten_count', 0)} Schichten = `{vel.get('last_21_tickets', 0)}` tkts / `{vel.get('last_21_sp', 0.0):.1f}` SP (mean `{vel.get('mean_tickets_per_schicht', 0.0)}` tkts / `{vel.get('mean_sp_per_schicht', 0.0)}` SP per Schicht). Graphical Gantt + Burn-Up attached (`v5_0_0_roadmap_burnup.png`).",
    ]
    return "\n".join(lines)


def _load_font(size, bold=False):
    from PIL import ImageFont

    candidates = (
        [
            "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
            "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf",
        ]
        if bold
        else [
            "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
            "/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf",
        ]
    )
    for path in candidates:
        if os.path.isfile(path):
            return ImageFont.truetype(path, size=size)
    return ImageFont.load_default()


def _draw_dashed_line(draw, x0, y0, x1, y1, fill, width=3, dash=14, gap=10):
    import math

    dx, dy = x1 - x0, y1 - y0
    dist = math.hypot(dx, dy)
    if dist <= 0:
        return
    ux, uy = dx / dist, dy / dist
    pos = 0.0
    while pos < dist:
        end = min(pos + dash, dist)
        draw.line(
            [(x0 + ux * pos, y0 + uy * pos), (x0 + ux * end, y0 + uy * end)],
            fill=fill,
            width=width,
        )
        pos += dash + gap


def _nice_axis_max(value, step_choices=(50, 100, 200, 250, 500, 1000)):
    target = max(float(value) * 1.12, 10.0)
    for step in step_choices:
        if target / step <= 5.5:
            return int(((int(target) + step - 1) // step) * step), step
    step = 1000
    return int(((int(target) + step - 1) // step) * step), step


def _build_burnup_x_axis_slots(hist, target_dt, as_of_dt):
    """
    Build X-axis slot labels from historical ISO weeks plus upcoming weeks up to target_dt.
    Deduplicates against full 'YYYY-KWww' ISO week keys (so year-boundary weeks like
    2026-KW01 vs 2027-KW01 never collide or drop) while emitting concise 'KWnn' display labels.
    """
    seen_full_weeks = []
    seen_set = set()
    x_labels = []
    for h in hist:
        full_wk = str(h.get("iso_week") or "").strip().upper()
        if full_wk:
            seen_full_weeks.append(full_wk)
            seen_set.add(full_wk)
        x_labels.append(full_wk.split("-")[-1] if "-" in full_wk else full_wk)

    future_slots = []
    last_wk_str = hist[-1]["iso_week"]
    try:
        _, _, last_wk_end = parse_iso_week(last_wk_str)
    except ValueError:
        last_wk_end = as_of_dt
    probe = last_wk_end + dt.timedelta(days=1)
    while probe < target_dt:
        full_wk = current_iso_week(probe).upper()
        if full_wk not in seen_set:
            seen_set.add(full_wk)
            future_slots.append(full_wk.split("-")[-1])
        probe += dt.timedelta(days=7)
    future_slots.append(f"M5 ({target_dt.strftime('%b %d')})")
    return x_labels + future_slots


def render_v5_roadmap_burnup_png(burnup_data, output_path=DEFAULT_V5_BURNUP_PNG, as_of_date=None):
    """
    Render a crisp, supersampled 2-panel high-DPI PNG (1600x980) via Pillow:
      - Top Panel: V5.0.0 Release Roadmap Gantt (M1..M5 + V5.1.0+ Horizon + Today marker)
      - Bottom Panel: V5.0.0 Scope Burn-Up Chart (Tickets & SP vs Target Date) + Queue/Velocity Breakdown
    """
    from PIL import Image, ImageDraw

    # Render at 2x resolution for crisp anti-aliased lines and typography, then LANCZOS downsample
    W, H = 3200, 1960
    img = Image.new("RGB", (W, H), "#F8FAFC")
    draw = ImageDraw.Draw(img)

    f_title = _load_font(44, bold=True)
    f_sub = _load_font(25, bold=False)
    f_h2 = _load_font(31, bold=True)
    f_kpi_lbl = _load_font(20, bold=True)
    f_kpi_val = _load_font(26, bold=True)
    f_body = _load_font(23, bold=False)
    f_body_b = _load_font(23, bold=True)
    f_small = _load_font(20, bold=False)
    f_small_b = _load_font(20, bold=True)
    f_tiny = _load_font(18, bold=False)

    as_of = as_of_date or burnup_data.get("as_of_date") or dt.date.today().isoformat()
    if isinstance(as_of, str):
        as_of_dt = dt.date.fromisoformat(as_of)
    else:
        as_of_dt = as_of
    target_str = burnup_data.get("target_release_date") or DEFAULT_V5_TARGET_RELEASE_DATE
    target_dt = dt.date.fromisoformat(target_str)

    comp = burnup_data["completed"]
    rem = burnup_data["remaining"]
    tot = burnup_data["total_scope"]
    prog = burnup_data["progress"]
    defr = burnup_data["deferred"]
    vel = burnup_data.get("velocity") or {}
    v5_m = burnup_data.get("v5_marker") or {}

    # ---------------- Header Card ----------------
    draw.rounded_rectangle([48, 36, W - 48, 256], radius=24, fill="#FFFFFF", outline="#E2E8F0", width=2)
    draw.text((84, 56), "aTrainingTracker V5.0.0 — Release Roadmap & Scope Burn-Up", fill="#0F172A", font=f_title)
    cut_txt = f"{v5_m.get('summary', '-- Release V5.0.0 --')} ({v5_m.get('key', 'ATT-5314')})"
    draw.text(
        (84, 112),
        f"As of {as_of_dt.isoformat()} ({burnup_data.get('iso_week', current_iso_week(as_of_dt))})   ·   "
        f"Target Release: {target_str}   ·   Cut-Line: Jira {cut_txt}",
        fill="#475569",
        font=f_sub,
    )

    kpis = [
        ("V5.0.0 TICKETS", f"{prog['tickets_percent']:.1f}% ({comp['tickets']:,} / {tot['tickets']:,})", "#1D4ED8", "#EFF6FF", "#BFDBFE"),
        ("V5.0.0 STORY POINTS", f"{prog['sp_percent']:.1f}% ({comp['sp']:,.0f} / {tot['sp']:,.0f} SP)", "#047857", "#ECFDF5", "#A7F3D0"),
        ("REMAINING V5.0.0", f"{rem['tickets']} Open ({rem['engineering_tickets']} Eng · {rem['po_and_systemtest_tickets']} PO/SYS.5)", "#B45309", "#FFFBEB", "#FDE68A"),
        ("DEFERRED POST-V5.0.0", f"{defr['total_tickets']} Deferred ({defr['total_sp']:,.0f} SP · V5.1–V6.0)", "#475569", "#F1F5F9", "#CBD5E1"),
    ]
    kpi_x0 = 84
    kpi_gap = 26
    kpi_w = (W - 168 - kpi_gap * 3) // 4
    for idx, (lbl, val, fg, bg, bdr) in enumerate(kpis):
        x0 = kpi_x0 + idx * (kpi_w + kpi_gap)
        draw.rounded_rectangle([x0, 156, x0 + kpi_w, 236], radius=14, fill=bg, outline=bdr, width=2)
        draw.text((x0 + 20, 166), lbl, fill=fg, font=f_kpi_lbl)
        draw.text((x0 + 20, 196), val, fill="#0F172A", font=f_kpi_val)

    # ---------------- Panel 1: Gantt Roadmap ----------------
    draw.rounded_rectangle([48, 282, W - 48, 956], radius=24, fill="#FFFFFF", outline="#E2E8F0", width=2)
    draw.text((84, 304), "1. V5.0.0 Release Roadmap & Milestone Timeline (M1–M5 + V5.1.0+ Horizon)", fill="#0F172A", font=f_h2)

    g_x_left, g_x_right = 760, W - 100
    g_y_top, g_y_bottom = 392, 888
    tl_start = dt.date(2026, 11, 23)  # Mon KW48
    tl_end = dt.date(2027, 1, 11)     # Mon KW02
    tl_days = float((tl_end - tl_start).days)

    def _date_to_x(d):
        frac = (d - tl_start).days / tl_days
        frac = max(0.0, min(1.0, frac))
        return g_x_left + frac * (g_x_right - g_x_left)

    # Weekly gridlines (Mondays)
    cur_mon = tl_start
    while cur_mon <= tl_end:
        gx = _date_to_x(cur_mon)
        draw.line([(gx, g_y_top), (gx, g_y_bottom)], fill="#E2E8F0", width=2)
        iso = cur_mon.isocalendar()
        lbl = f"KW{iso.week:02d} ({cur_mon.strftime('%b %d')})"
        tb = draw.textbbox((0, 0), lbl, font=f_small)
        tw = tb[2] - tb[0]
        tx = max(g_x_left - 20, min(gx - tw / 2, g_x_right - tw + 10))
        draw.text((tx, g_y_top - 32), lbl, fill="#64748B", font=f_small)
        cur_mon += dt.timedelta(days=7)

    # Subtle alternating row bands
    gantt_rows = list(V5_MILESTONES) + [
        {
            "id": "V5.1+",
            "label": "V5.1.0+ Horizon (Deferred)",
            "kind": "phase",
            "start": (target_dt + dt.timedelta(days=1)).isoformat(),
            "end": tl_end.isoformat(),
            "note": f"V5.1: {defr['buckets']['v5_1']['tickets']} tkts · V5.2+: {defr['buckets']['v5_2_plus']['tickets']} tkts",
            "color": "#64748B",
        }
    ]
    row_h = (g_y_bottom - g_y_top) / len(gantt_rows)
    for r_idx, row in enumerate(gantt_rows):
        ry0 = g_y_top + r_idx * row_h
        ry1 = ry0 + row_h
        rcy = (ry0 + ry1) / 2.0
        if r_idx % 2 == 1:
            draw.rectangle([84, ry0, g_x_right, ry1], fill="#F8FAFC")
        draw.line([(84, ry1), (g_x_right, ry1)], fill="#F1F5F9", width=2)
        draw.text((96, rcy - 14), row["label"], fill="#1E293B", font=f_body_b)

        s_dt = dt.date.fromisoformat(row["start"])
        e_dt = dt.date.fromisoformat(row["end"])
        if row["id"] == "M5":
            s_dt = e_dt = target_dt

        if row["kind"] == "milestone":
            # M3 (beta cut at end of M2 / Dec 13) aligns cleanly at the M2/M4 boundary (Dec 14 00:00)
            m_dt = (s_dt + dt.timedelta(days=1)) if row["id"] == "M3" else s_dt
            mx = _date_to_x(m_dt)
            r = 19
            poly = [(mx, rcy - r), (mx + r, rcy), (mx, rcy + r), (mx - r, rcy)]
            draw.polygon(poly, fill=row["color"], outline="#FFFFFF")
            note = row["note"]
            if row["id"] == "M5":
                note = f"{target_dt.strftime('%b %d')} · Target GA"
                _draw_dashed_line(draw, mx, g_y_top, mx, g_y_bottom, fill="#059669", width=4, dash=12, gap=8)
            nb = draw.textbbox((0, 0), note, font=f_body_b)
            nw = nb[2] - nb[0]
            # Place M1 label to the left of the diamond so the TODAY (Nov 30) line never crosses it
            if row["id"] == "M1" and (mx - r - 18 - nw) > g_x_left:
                draw.text((mx - r - 18 - nw, rcy - 13), note, fill="#0F172A", font=f_body_b)
            else:
                draw.text((mx + r + 16, rcy - 13), note, fill="#0F172A", font=f_body_b)
        else:
            bx0 = _date_to_x(s_dt)
            bx1 = _date_to_x(e_dt + dt.timedelta(days=1))
            if bx1 - bx0 < 24:
                bx1 = bx0 + 24
            bar_y0, bar_y1 = rcy - 24, rcy + 24
            draw.rounded_rectangle([bx0, bar_y0, bx1, bar_y1], radius=12, fill=row["color"])
            note = row["note"]
            if row["id"] == "M2":
                note = f"KW49–KW50 · {rem['engineering_tickets']} Eng tkts"
            nb = draw.textbbox((0, 0), note, font=f_small_b)
            nw = nb[2] - nb[0]
            if nw + 28 <= (bx1 - bx0):
                draw.text(((bx0 + bx1 - nw) / 2.0, rcy - 12), note, fill="#FFFFFF", font=f_small_b)
            else:
                draw.text((bx1 + 14, rcy - 12), note, fill="#334155", font=f_small_b)

    # Today vertical marker line + bottom pill badge (zero overlap with top KW headers)
    if tl_start <= as_of_dt <= tl_end:
        tx = _date_to_x(as_of_dt)
        _draw_dashed_line(draw, tx, g_y_top, tx, g_y_bottom + 8, fill="#DC2626", width=4, dash=12, gap=8)
        badge_txt = f"TODAY ({as_of_dt.strftime('%b %d')})"
        bb = draw.textbbox((0, 0), badge_txt, font=f_small_b)
        bw = (bb[2] - bb[0]) + 28
        bx = max(g_x_left, min(tx - bw / 2.0, g_x_right - bw))
        draw.rounded_rectangle([bx, g_y_bottom + 10, bx + bw, g_y_bottom + 46], radius=10, fill="#DC2626")
        draw.text((bx + 14, g_y_bottom + 16), badge_txt, fill="#FFFFFF", font=f_small_b)

    # ---------------- Panel 2: Scope Burn-Up Chart + Breakdown ----------------
    draw.rounded_rectangle([48, 982, W - 48, 1894], radius=24, fill="#FFFFFF", outline="#E2E8F0", width=2)
    draw.text((84, 1004), "2. V5.0.0 Scope Burn-Up (Completed vs. Remaining Tickets & Story Points)", fill="#0F172A", font=f_h2)

    # Legend strip directly under title (clean separation above plot)
    leg_y = 1054
    leg_items = [
        ("Completed Tickets (Left Axis)", "#2563EB", "solid"),
        ("Completed Story Points (Right Axis)", "#EA580C", "solid"),
        (f"Total V5.0.0 Scope Ceiling ({tot['tickets']:,} tkts)", "#1E3A8A", "dashed"),
        (f"Target Projection ({target_str})", "#059669", "dotted"),
    ]
    lx = 84
    for lbl, col, style in leg_items:
        if style == "solid":
            draw.line([(lx, leg_y + 12), (lx + 42, leg_y + 12)], fill=col, width=6)
            draw.ellipse([lx + 14, leg_y + 5, lx + 28, leg_y + 19], fill=col)
        elif style == "dashed":
            _draw_dashed_line(draw, lx, leg_y + 12, lx + 42, leg_y + 12, fill=col, width=4, dash=10, gap=6)
        else:
            _draw_dashed_line(draw, lx, leg_y + 12, lx + 42, leg_y + 12, fill=col, width=4, dash=5, gap=5)
        draw.text((lx + 52, leg_y), lbl, fill="#334155", font=f_small_b)
        tb = draw.textbbox((0, 0), lbl, font=f_small_b)
        lx += (tb[2] - tb[0]) + 92

    # Plot bounds (left side) + Dedicated Breakdown Panel (right side, zero overlap)
    p_x_left, p_x_right = 216, 2140
    p_y_top, p_y_bottom = 1134, 1784

    # Build X-axis slots: historical ISO weeks + upcoming weeks up to M5 target (deduped by full YYYY-KWww)
    hist = list(burnup_data.get("weekly_history") or [])
    if not hist:
        hist = [{
            "iso_week": burnup_data.get("iso_week", current_iso_week(as_of_dt)),
            "cumulative_tickets": comp["tickets"],
            "cumulative_sp": comp["sp"],
        }]
    all_slots = _build_burnup_x_axis_slots(hist, target_dt, as_of_dt)
    n_slots = max(len(all_slots), 2)

    def _slot_to_x(idx):
        return p_x_left + (idx / float(n_slots - 1)) * (p_x_right - p_x_left)

    y_t_max, y_t_step = _nice_axis_max(max(tot["tickets"], comp["tickets"], 10))
    y_sp_max, y_sp_step = _nice_axis_max(max(tot["sp"], comp["sp"], 10))

    def _t_to_y(val):
        return p_y_bottom - (float(val) / y_t_max) * (p_y_bottom - p_y_top)

    def _sp_to_y(val):
        return p_y_bottom - (float(val) / y_sp_max) * (p_y_bottom - p_y_top)

    # Background plot frame + horizontal gridlines
    draw.rectangle([p_x_left, p_y_top, p_x_right, p_y_bottom], fill="#FAFCFF", outline="#CBD5E1", width=2)
    n_ticks = 5
    for i in range(n_ticks + 1):
        frac = i / float(n_ticks)
        gy = p_y_bottom - frac * (p_y_bottom - p_y_top)
        if 0 < i < n_ticks:
            draw.line([(p_x_left, gy), (p_x_right, gy)], fill="#E2E8F0", width=2)
        t_val = int(round(frac * y_t_max))
        sp_val = int(round(frac * y_sp_max))
        t_lbl = f"{t_val:,}"
        tb = draw.textbbox((0, 0), t_lbl, font=f_small)
        draw.text((p_x_left - (tb[2] - tb[0]) - 16, gy - 11), t_lbl, fill="#1D4ED8", font=f_small)
        sp_lbl = f"{sp_val:,}"
        draw.text((p_x_right + 16, gy - 11), sp_lbl, fill="#EA580C", font=f_small)

    # Axis titles
    t_hdr_b = draw.textbbox((0, 0), "Tickets", font=f_small_b)
    draw.text((p_x_left - (t_hdr_b[2] - t_hdr_b[0]) - 16, p_y_top - 32), "Tickets", fill="#1D4ED8", font=f_small_b)
    draw.text((p_x_right + 16, p_y_top - 32), "Story Points", fill="#EA580C", font=f_small_b)

    # Vertical gridlines & X-axis labels
    for idx, sl in enumerate(all_slots):
        sx = _slot_to_x(idx)
        if 0 < idx < n_slots - 1:
            draw.line([(sx, p_y_top), (sx, p_y_bottom)], fill="#F1F5F9", width=2)
        sb = draw.textbbox((0, 0), sl, font=f_small_b if idx == n_slots - 1 else f_small)
        sw = sb[2] - sb[0]
        draw.text(
            (sx - sw / 2.0, p_y_bottom + 18),
            sl,
            fill="#059669" if idx == n_slots - 1 else "#475569",
            font=f_small_b if idx == n_slots - 1 else f_small,
        )

    # Target release vertical dashed line at final slot
    target_slot_x = _slot_to_x(n_slots - 1)
    _draw_dashed_line(draw, target_slot_x, p_y_top, target_slot_x, p_y_bottom, fill="#059669", width=4, dash=10, gap=8)

    # Scope ceiling horizontal dashed line
    ceil_y = _t_to_y(tot["tickets"])
    _draw_dashed_line(draw, p_x_left, ceil_y, p_x_right, ceil_y, fill="#1E3A8A", width=4, dash=14, gap=10)
    ceil_lbl = f"V5.0.0 Scope Ceiling: {tot['tickets']:,} tickets / {tot['sp']:,.0f} SP"
    cb = draw.textbbox((0, 0), ceil_lbl, font=f_small_b)
    cw = cb[2] - cb[0]
    draw.rounded_rectangle([p_x_right - cw - 36, ceil_y - 44, p_x_right - 12, ceil_y - 8], radius=8, fill="#EFF6FF", outline="#BFDBFE", width=1)
    draw.text((p_x_right - cw - 24, ceil_y - 38), ceil_lbl, fill="#1E3A8A", font=f_small_b)

    # Completed Tickets shaded area + curve
    t_pts = [(_slot_to_x(i), _t_to_y(h["cumulative_tickets"])) for i, h in enumerate(hist)]
    sp_pts = [(_slot_to_x(i), _sp_to_y(h["cumulative_sp"])) for i, h in enumerate(hist)]
    if len(t_pts) >= 2:
        poly_pts = [(t_pts[0][0], p_y_bottom)] + t_pts + [(t_pts[-1][0], p_y_bottom)]
        draw.polygon(poly_pts, fill="#DBEAFE")
        draw.line(t_pts, fill="#2563EB", width=7)
        draw.line(sp_pts, fill="#EA580C", width=5)

    # Dotted projection line from latest actual ticket count to Total Scope at M5 Target
    if t_pts:
        _draw_dashed_line(draw, t_pts[-1][0], t_pts[-1][1], target_slot_x, ceil_y, fill="#059669", width=5, dash=8, gap=8)
        # Target star/circle at M5 intersection
        draw.ellipse([target_slot_x - 11, ceil_y - 11, target_slot_x + 11, ceil_y + 11], fill="#059669", outline="#FFFFFF", width=3)

    # Data markers + non-overlapping value labels (Tickets cleanly above both curves, SP cleanly below both curves)
    for i, (tx, ty) in enumerate(t_pts):
        draw.ellipse([tx - 10, ty - 10, tx + 10, ty + 10], fill="#2563EB", outline="#FFFFFF", width=3)
        sy = sp_pts[i][1] if i < len(sp_pts) else ty
        lbl = f"{hist[i]['cumulative_tickets']:,}"
        lb = draw.textbbox((0, 0), lbl, font=f_small_b)
        lw = lb[2] - lb[0]
        ly = max(p_y_top + 6, min(ty, sy) - (52 if i == 0 else 38))
        lx_txt = max(p_x_left + 6, tx - lw / 2.0)
        if abs(ly - (ceil_y - 38)) < 26 and tx > p_x_right - 650:
            ly = max(ty, sy) + 22
        draw.text((lx_txt, ly), lbl, fill="#1D4ED8", font=f_small_b)

    for i, (sx, sy) in enumerate(sp_pts):
        draw.rectangle([sx - 8, sy - 8, sx + 8, sy + 8], fill="#EA580C", outline="#FFFFFF", width=2)
        ty = t_pts[i][1] if i < len(t_pts) else sy
        lbl = f"{int(round(hist[i]['cumulative_sp'])):,} SP"
        lb = draw.textbbox((0, 0), lbl, font=f_tiny)
        lw = lb[2] - lb[0]
        if i == 0 and sy > p_y_bottom - 130:
            # First point near origin: place cleanly to the right of marker so it never crowds 0 / left axis
            draw.text((sx + 18, min(p_y_bottom - 28, max(ty, sy) + 6)), lbl, fill="#C2410C", font=f_tiny)
        else:
            ly = min(p_y_bottom - 28, max(ty, sy) + 22)
            lx_txt = max(p_x_left + 8, sx - lw / 2.0)
            draw.text((lx_txt, ly), lbl, fill="#C2410C", font=f_tiny)

    # ---------------- Right-Side Breakdown Card (Zero Plot Overlap) ----------------
    bx0, by0, bx1, by1 = 2296, p_y_top, W - 84, p_y_bottom
    draw.rounded_rectangle([bx0, by0, bx1, by1], radius=18, fill="#F8FAFC", outline="#CBD5E1", width=2)
    draw.text((bx0 + 26, by0 + 20), "Remaining V5.0.0 Queues", fill="#0F172A", font=f_body_b)

    q_order = [
        ("active_sprint", "#2563EB"),
        ("approved_queue", "#0284C7"),
        ("backlog_above_marker", "#6366F1"),
        ("po_acceptance", "#D97706"),
        ("po_systemtest", "#7C3AED"),
    ]
    max_q_tkts = max([rem["queues"][k]["tickets"] for k, _ in q_order] + [1])
    qy = by0 + 68
    bar_max_w = (bx1 - bx0) - 52
    for qk, qcol in q_order:
        qd = rem["queues"][qk]
        draw.text((bx0 + 26, qy), qd["label"], fill="#334155", font=f_small_b)
        val_txt = f"{qd['tickets']} tkts · {qd['sp']:.0f} SP"
        vb = draw.textbbox((0, 0), val_txt, font=f_small)
        draw.text((bx1 - 26 - (vb[2] - vb[0]), qy), val_txt, fill="#0F172A", font=f_small)
        bar_y = qy + 30
        draw.rounded_rectangle([bx0 + 26, bar_y, bx0 + 26 + bar_max_w, bar_y + 14], radius=7, fill="#E2E8F0")
        fill_w = max(10, int(bar_max_w * (qd["tickets"] / float(max_q_tkts)))) if qd["tickets"] > 0 else 0
        if fill_w > 0:
            draw.rounded_rectangle([bx0 + 26, bar_y, bx0 + 26 + fill_w, bar_y + 14], radius=7, fill=qcol)
        qy += 64

    # Velocity & Deferred Summary inside the right card
    draw.line([(bx0 + 26, qy + 6), (bx1 - 26, qy + 6)], fill="#CBD5E1", width=2)
    vy = qy + 24
    draw.text((bx0 + 26, vy), "Historical Velocity (aaa-v2)", fill="#0F172A", font=f_body_b)
    draw.text(
        (bx0 + 26, vy + 36),
        f"Last {vel.get('last_21_schichten_count', 0)} Schichten (~1w): {vel.get('last_21_tickets', 0)} tkts · {vel.get('last_21_sp', 0.0):.0f} SP",
        fill="#334155",
        font=f_small,
    )
    draw.text(
        (bx0 + 26, vy + 66),
        f"Mean / Schicht (N={vel.get('aaa_v2_schichten', 0)}): {vel.get('mean_tickets_per_schicht', 0.0):.1f} tkts · {vel.get('mean_sp_per_schicht', 0.0):.1f} SP",
        fill="#334155",
        font=f_small,
    )

    dy = vy + 114
    draw.line([(bx0 + 26, dy), (bx1 - 26, dy)], fill="#CBD5E1", width=2)
    draw.text((bx0 + 26, dy + 16), "Deferred Post-V5.0.0 Scope", fill="#0F172A", font=f_body_b)
    v51_b = defr["buckets"]["v5_1"]
    v52_b = defr["buckets"]["v5_2_plus"]
    draw.text((bx0 + 26, dy + 52), f"V5.1 (next): {v51_b['tickets']} tkts · {v51_b['sp']:.0f} SP", fill="#475569", font=f_small)
    draw.text((bx0 + 26, dy + 82), f"V5.2–V6.0+: {v52_b['tickets']} tkts · {v52_b['sp']:.0f} SP", fill="#475569", font=f_small)

    # ---------------- Footer ----------------
    src_note = "Jira V5.0.0.releaseDate" if burnup_data.get("target_date_source") == "jira" else "release_plan.md baseline (pending PO Jira admin entry)"
    draw.text(
        (56, H - 46),
        f"Generated by tools/method_scorecard.py  ·  ATT-9524 (ASPICE 4.0 MAN.3 / Finding C-10)  ·  Target Date Source: {src_note}",
        fill="#64748B",
        font=f_tiny,
    )

    # Downsample 2x -> 1x (1600x980) for crisp high-DPI presentation
    final_img = img.resize((W // 2, H // 2), Image.Resampling.LANCZOS)
    os.makedirs(os.path.dirname(os.path.abspath(output_path)), exist_ok=True)
    final_img.save(output_path, format="PNG", optimize=True)
    return output_path


def sync_v5_release_burnup_to_weekly_retro(
    iso_week=None,
    repo_root=REPO_ROOT,
    role="coordinator",
    output_path=None,
    upload_png=True,
    as_of_date=None,
):
    """
    Collect live V5.0.0 burn-up metrics, render docs/management/v5_0_0_roadmap_burnup.png,
    upsert the weekly burn-up comment on the rolling Wochen Review & Retro ticket, and
    attach/replace v5_0_0_roadmap_burnup.png on that Jira ticket.
    """
    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import jira_util

    burnup = collect_v5_release_burnup(repo_root=repo_root, role=role, as_of_date=as_of_date)
    target_week = iso_week or burnup.get("iso_week") or current_iso_week()
    png_path = output_path or os.path.join(repo_root, "docs", "management", "v5_0_0_roadmap_burnup.png")
    render_v5_roadmap_burnup_png(burnup, output_path=png_path, as_of_date=burnup.get("as_of_date"))

    weekly_key = jira_util.ensure_weekly_retro_ticket(role=role, target_week=target_week)
    marker = f"[v5-release-burnup:{target_week}]"
    md = render_v5_burnup_markdown(burnup, iso_week=target_week)
    existing = jira_util.find_weekly_rollup_comment(weekly_key, marker, role=role)
    if existing is not None:
        existing_text = (existing.get("text") or "").strip()
        expected_full = f"{jira_util.get_comment_prefix(role)}{md}".strip()
        if existing_text != expected_full and existing_text != md.strip():
            comment_id = existing.get("id")
            updated_ok = False
            if comment_id:
                try:
                    jira_util.update_comment(weekly_key, comment_id, md, role=role)
                    print(f"Updated V5.0.0 release burn-up {marker} in place on {weekly_key} (comment {comment_id}).")
                    updated_ok = True
                except Exception as exc:
                    print(
                        f"Warning: Could not update burn-up comment {comment_id} on {weekly_key} as {role} ({exc}); posting new comment.",
                        file=sys.stderr,
                    )
            if not updated_ok:
                jira_util.add_comment(weekly_key, md, role=role)
                print(f"Posted V5.0.0 release burn-up {marker} to {weekly_key} (fallback after update error).")
    else:
        jira_util.add_comment(weekly_key, md, role=role)
        print(f"Posted V5.0.0 release burn-up {marker} to {weekly_key}.")

    if upload_png and os.path.isfile(png_path):
        if hasattr(jira_util, "replace_attachment"):
            jira_util.replace_attachment(weekly_key, png_path, role=role)
        else:
            jira_util.upload_attachment(weekly_key, png_path, role=role, exit_on_error=False)
    return weekly_key, png_path, burnup


def main(argv=None):
    parser = argparse.ArgumentParser(description="Compute and post the Lean AAA v2 weekly method scorecard.")
    parser.add_argument("--week", default=current_iso_week(), help="ISO week (e.g. 2026-KW47)")
    parser.add_argument("--ref", default="develop", help="Git ref to inspect (default: develop)")
    parser.add_argument("--process-version", default="aaa-v2", help="Process version label (default: aaa-v2)")
    parser.add_argument("--filter-process-version", action="store_true", help="Filter process_metrics.jsonl strictly to --process-version")
    parser.add_argument("--baseline", default=DEFAULT_BASELINE_PATH, help="Baseline JSON path")
    parser.add_argument("--po-minutes", type=float, default=None, help="Explicit measured PO minutes for this week")
    parser.add_argument("--no-jira", action="store_true", help="Skip live Jira queries (offline/test mode)")
    parser.add_argument("--record", action="store_true", help="Upsert record into docs/engineering/metrics/method_scorecard.jsonl")
    parser.add_argument("--post-to-weekly-retro", action="store_true", help="Post idempotent scorecard comment to Wochen Review & Retro")
    parser.add_argument("--v5-burnup-png", default=None, help="Generate live V5.0.0 Gantt + Burn-Up PNG at the given path")
    parser.add_argument("--post-v5-burnup", action="store_true", help="Generate V5.0.0 Gantt + Burn-Up PNG and post/upload to Wochen Review & Retro")
    parser.add_argument("--json", action="store_true", help="Print full JSON instead of markdown")
    parser.add_argument("--as", dest="role", default="coordinator", help="Jira role account (default: coordinator)")
    args = parser.parse_args(argv)

    if args.post_v5_burnup:
        wk_key, png_path, burnup = sync_v5_release_burnup_to_weekly_retro(
            iso_week=args.week,
            repo_root=REPO_ROOT,
            role=args.role,
            output_path=args.v5_burnup_png,
            upload_png=True,
        )
        print(f"V5.0.0 Burn-Up synced to {wk_key} (PNG: {png_path}).")
        if args.json:
            print(json.dumps(burnup, indent=2, sort_keys=True))
        else:
            print(render_v5_burnup_markdown(burnup, iso_week=args.week))
        return 0

    if args.v5_burnup_png:
        burnup = collect_v5_release_burnup(repo_root=REPO_ROOT, role=args.role)
        render_v5_roadmap_burnup_png(burnup, output_path=args.v5_burnup_png)
        print(f"Generated V5.0.0 Gantt + Burn-Up PNG at {args.v5_burnup_png}.")
        if args.json:
            print(json.dumps(burnup, indent=2, sort_keys=True))
        else:
            print(render_v5_burnup_markdown(burnup, iso_week=args.week))
        return 0

    card = compute_scorecard(
        iso_week=args.week,
        repo_root=REPO_ROOT,
        ref=args.ref,
        process_version=args.process_version,
        baseline_path=args.baseline,
        po_minutes_override=args.po_minutes,
        query_jira=not args.no_jira,
        role=args.role,
        filter_process_version=args.filter_process_version,
    )
    if args.record:
        persist_scorecard_jsonl(card)
    if args.post_to_weekly_retro:
        post_scorecard_to_weekly_retro(card, role=args.role)

    if args.json:
        print(json.dumps(card, indent=2, sort_keys=True))
    else:
        print(render_scorecard_markdown(card))
    return 0


if __name__ == "__main__":
    sys.exit(main())
