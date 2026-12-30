"""Modularized Jira subsystem `weekly_reviews` behind `tools/jira_util.py`."""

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

def parse_coverage_matrix_paths(target_path_cell):
    """
    ATT-10094: Parse a coverage_matrix.md Target Path(s) cell into clean repo-relative paths.
    Supports single backticked paths, comma-separated multi-path cells, and unbackticked CSV paths.
    """
    if not target_path_cell:
        return []
    backticked = re.findall(r"`([^`]+)`", target_path_cell)
    if backticked:
        return [p.strip() for p in backticked if p.strip()]
    cleaned = re.sub(r"\s*\([^)]*\)", "", target_path_cell)
    return [p.strip() for p in cleaned.split(",") if p.strip()]


def parse_coverage_matrix_rows(matrix_path=None, repo_root=None):
    """
    ATT-10094: Parse all subsystem rows from docs/engineering/code_reviews/coverage_matrix.md.
    Returns a list of dicts with domain, target_path, target_paths, last_date, last_sha,
    gemini_model, claude_model, status, and next_target.
    """
    if repo_root is None:
        repo_root = os.path.dirname(os.path.dirname(os.path.abspath(_facade_file())))
    if matrix_path is None:
        matrix_path = os.path.join(repo_root, "docs", "engineering", "code_reviews", "coverage_matrix.md")

    if not os.path.isfile(matrix_path):
        return []

    subsystems = []
    with open(matrix_path, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line.startswith("|") or line.startswith("| :---"):
                continue
            cols = [c.strip() for c in line.split("|")[1:-1]]
            if len(cols) < 7:
                continue
            domain, target_path, last_date, last_sha, gemini_model, claude_model, status = cols[:7]
            next_target = cols[7].strip("` ") if len(cols) > 7 else ""
            if domain == "Subsystem Domain":
                continue
            clean_target_path = re.sub(r"\s*,\s*", ", ", target_path.replace("`", "").strip())
            subsystems.append({
                "domain": domain.strip("`"),
                "target_path": clean_target_path,
                "target_paths": parse_coverage_matrix_paths(target_path),
                "last_date": last_date.strip("` "),
                "last_sha": last_sha.strip("` "),
                "gemini_model": gemini_model.strip("` "),
                "claude_model": claude_model.strip("` "),
                "status": status.strip("` ").upper(),
                "next_target": next_target,
            })
    return subsystems


def is_claude_completion_eligible_status(status):
    """Return True if a coverage_matrix.md status represents an incomplete Gemini-only/pending slice."""
    norm = str(status or "").strip("` ").upper()
    return norm == "AUDITED_GEMINI_ONLY" or norm.startswith("PENDING")


def _review_domain_slug(domain):
    return re.sub(r"[^a-z0-9]+", "_", str(domain or "").lower()).strip("_")


def find_existing_code_review_report(domain, last_date=None, reviews_dir=None, repo_root=None):
    """
    ATT-10516 (G50-03 / C50-06): Resolve the existing Gemini-audited code review report
    path for a coverage_matrix.md subsystem domain (e.g. YYYY-MM-DD_dual_vendor_code_review_<slug>.md).
    Returns repo-relative path if repo_root contains reviews_dir, else full path or None.
    """
    if repo_root is None:
        repo_root = os.path.dirname(os.path.dirname(os.path.abspath(_facade_file())))
    if reviews_dir is None:
        reviews_dir = os.path.join(repo_root, "docs", "engineering", "code_reviews")
    if not os.path.isdir(reviews_dir):
        return None

    slug = _review_domain_slug(domain)
    date_str = str(last_date or "").strip()
    candidates = []
    if re.match(r"^\d{4}-\d{2}-\d{2}$", date_str) and slug:
        candidates.append(f"{date_str}_dual_vendor_code_review_{slug}.md")
    if slug:
        pat = re.compile(rf"^\d{{4}}-\d{{2}}-\d{{2}}_dual_vendor_code_review_{re.escape(slug)}\.md$")
        for fname in sorted(os.listdir(reviews_dir), reverse=True):
            if pat.match(fname) and fname not in candidates:
                candidates.append(fname)
    if re.match(r"^\d{4}-\d{2}-\d{2}$", date_str):
        candidates.append(f"{date_str}_dual_vendor_code_review.md")

    for fname in candidates:
        full_path = os.path.join(reviews_dir, fname)
        if os.path.isfile(full_path):
            try:
                rel = os.path.relpath(full_path, repo_root)
                if not rel.startswith(".."):
                    return rel.replace(os.sep, "/")
            except ValueError as _exc:
                _log_swallowed_exception("weekly_reviews.find_existing_code_review_report:101", _exc)
            return full_path
    return None


def _parse_review_date_for_sort(d_str):
    try:
        return ju.datetime.strptime(str(d_str or "").strip(), "%Y-%m-%d")
    except Exception:
        return ju.datetime.min


def get_incomplete_claude_review_subsystems(matrix_path=None, reviews_dir=None, repo_root=None):
    """
    ATT-10516 (G50-03 / C50-06): Return all coverage_matrix.md rows eligible for
    Claude-completion mode (AUDITED_GEMINI_ONLY or PENDING*), sorted oldest-first by Last Audited Date,
    each enriched with its existing_report path when present.
    """
    rows = parse_coverage_matrix_rows(matrix_path=matrix_path, repo_root=repo_root)
    incomplete = [dict(r) for r in rows if is_claude_completion_eligible_status(r.get("status"))]
    incomplete.sort(key=lambda r: _parse_review_date_for_sort(r.get("last_date")))
    for row in incomplete:
        row["existing_report"] = find_existing_code_review_report(
            row.get("domain"),
            last_date=row.get("last_date"),
            reviews_dir=reviews_dir,
            repo_root=repo_root,
        )
        row["claude_completion_eligible"] = True
    return incomplete


def get_next_review_subsystem_entry(matrix_path=None, reviews_dir=None, repo_root=None):
    """
    ATT-10516: Same 3-tier priority selection as get_next_review_subsystem(), returning
    the full coverage_matrix.md row dict enriched with existing_report and claude_completion_eligible.
    """
    subsystems = parse_coverage_matrix_rows(matrix_path=matrix_path, repo_root=repo_root)
    if not subsystems:
        return {
            "domain": "tracker/",
            "target_path": "app/src/main/java/com/atrainingtracker/trainingtracker/tracker/",
            "target_paths": ["app/src/main/java/com/atrainingtracker/trainingtracker/tracker/"],
            "last_date": "-",
            "last_sha": "-",
            "gemini_model": "-",
            "claude_model": "-",
            "status": "UNREVIEWED",
            "next_target": "",
            "existing_report": None,
            "claude_completion_eligible": False,
        }

    chosen = None
    for s in subsystems:
        if s["status"] == "UNREVIEWED":
            chosen = dict(s)
            break

    if chosen is None:
        incomplete_dual_vendor = [
            s for s in subsystems
            if is_claude_completion_eligible_status(s.get("status"))
        ]
        if incomplete_dual_vendor:
            chosen = dict(min(incomplete_dual_vendor, key=lambda s: _parse_review_date_for_sort(s.get("last_date"))))

    if chosen is None:
        audited = [s for s in subsystems if s["status"] == "AUDITED"]
        pool = audited if audited else subsystems
        chosen = dict(min(pool, key=lambda s: _parse_review_date_for_sort(s.get("last_date"))))

    chosen["existing_report"] = find_existing_code_review_report(
        chosen.get("domain"),
        last_date=chosen.get("last_date"),
        reviews_dir=reviews_dir,
        repo_root=repo_root,
    )
    chosen["claude_completion_eligible"] = is_claude_completion_eligible_status(chosen.get("status"))
    return chosen


def get_next_review_subsystem(matrix_path=None, repo_root=None):
    """
    REQ-PRO-095.2 / REQ-PRO-095.3 / ATT-10095 / ATT-10094 / ATT-10297:
    Parses docs/engineering/code_reviews/coverage_matrix.md and returns
    the next target subsystem to audit: (domain, target_path, status).
    3-tier priority order:
      1. First UNREVIEWED subsystem (so all packages get an initial review pass first),
      2. Once zero UNREVIEWED rows remain, oldest incomplete dual-vendor row
         (AUDITED_GEMINI_ONLY or PENDING* such as PENDING / EXTERNAL HANDOFF REQUIRED)
         by Last Audited Date (so slices missed by Claude get priority on the next cycle),
      3. Otherwise oldest AUDITED row by Last Audited Date.
    """
    chosen = get_next_review_subsystem_entry(matrix_path=matrix_path, repo_root=repo_root)
    return (chosen["domain"], chosen["target_path"], chosen["status"])


def build_code_review_ticket_payload(
    target_domain,
    target_path,
    target_status="UNREVIEWED",
    week_label=None,
    today_str=None,
    last_sha=None,
    last_date=None,
    gemini_model=None,
    existing_report=None,
    claude_completion=None,
):
    """
    ATT-10516 (G50-03 / C50-06): Build (summary, description, labels) for either:
    - Claude-completion mode (when claude_completion=True or claude_completion is None
      and target_status is AUDITED_GEMINI_ONLY / PENDING*), reviewing the existing
      Gemini-audited slice at its recorded SHA without re-running Google Gemini, OR
    - Full dual-vendor mode (UNREVIEWED / AUDITED / claude_completion=False).
    """
    if week_label is None:
        iso_year, iso_week, _ = ju.datetime.now().isocalendar()
        week_label = f"{iso_year}-KW{iso_week:02d}"
    if today_str is None:
        today_str = ju.datetime.now().strftime("%Y-%m-%d")

    use_claude_completion = (
        bool(claude_completion)
        if claude_completion is not None
        else is_claude_completion_eligible_status(target_status)
    )
    if use_claude_completion:
        sha_display = (last_sha or "").strip() or "<recorded SHA in coverage_matrix.md>"
        date_display = (last_date or "").strip() or "<recorded date>"
        gemini_display = (gemini_model or "").strip() or "Google Gemini"
        slug = _review_domain_slug(target_domain) or "slice"
        report_display = existing_report or f"docs/engineering/code_reviews/{date_display}_dual_vendor_code_review_{slug}.md"
        summary = f"Weekly Dual-Vendor Code Review (Claude Completion) - {target_domain} ({week_label})"
        desc = (
            f"h2. Weekly Code & Architecture Review — Claude-Completion Mode ({week_label})\n"
            f"*Mode*: Claude-Completion (ATT-10516 / G50-03 / C50-06) — Pass B Anthropic Claude completion ONLY (do NOT re-run Google Gemini Pass A).\n"
            f"*Target Subsystem*: `{target_domain}` ({target_path})\n"
            f"*Matrix Status*: `{target_status}` | *Recorded Audited Commit SHA*: `{sha_display}` (Gemini Pass A Date: `{date_display}`, Gemini Model: `{gemini_display}`)\n"
            f"*Existing Report to Update In-Place*: `{report_display}`\n"
            f"*Dual AI Vendors*: Pass A complete ({gemini_display}); Pass B requires Current Top Model of Anthropic Claude (`claude-sonnet-5-5-high` `MODEL_PLACEHOLDER_M405` or `claude-opus-5-5-high` `MODEL_PLACEHOLDER_M402`, REQ-PRO-095.1).\n\n"
            "h3. Claude-Completion Execution Protocol\n"
            f"1. Do NOT re-run Google Gemini Pass A — reuse the completed Gemini Pass A audit recorded at `{sha_display}` in `{report_display}`.\n"
            f"2. Spawn a fresh blind Anthropic Claude session (`claude-sonnet-5-5-high` `M405` or `claude-opus-5-5-high` `M402`) to audit `{target_domain}` at recorded SHA `{sha_display}` (noting any critical post-SHA delta if present) covering:\n"
            "   - Concurrency & thread safety (coroutine dispatchers, race conditions)\n"
            "   - Resource leaks (SQLite cursors, broadcast receivers, memory)\n"
            "   - Architectural boundaries, monolith complexity & repository encapsulation\n"
            "   - Defensive error handling and test assertion validity\n"
            "   - Only read Pass A findings AFTER Claude freezes its independent Pass B findings list.\n"
            "3. Claude Non-Simulation Protocol (ATT-8426, ATT-10095): Antigravity agents running on Google models SHALL NEVER simulate or fabricate Anthropic Claude evaluations. If Anthropic Claude weekly quota is verified at `0%` via `swarm(action=\"models\", all=true)` (ATT-9546 / ATT-10095), record `Claude Model: SKIPPED (claude_quota_exhausted)` and `Status: AUDITED_GEMINI_ONLY` in the report and `coverage_matrix.md` without simulating Claude. Otherwise, if external Claude API / CLI execution is unavailable without verified `0%` quota exhaustion, keep status strictly as PENDING / EXTERNAL HANDOFF REQUIRED until genuine external review completes.\n"
            f"4. Reconcile Claude Pass B findings and severity adjudication in-place inside `{report_display}` (Sections 2.2 & 3; record `conv_id` and `planModel`).\n"
            "5. File any newly discovered defects/refactorings as Jira tickets under Epic ATT-232 (or relevant active product/remediation Epic) without auto-implementing (`Rule 5.1`).\n"
            f"6. Update `{target_domain}` row in `docs/engineering/code_reviews/coverage_matrix.md` from `{target_status}` to `AUDITED` with executed Claude model and bump matrix patch version.\n"
        )
        labels = ["process", "code-review", "dual-vendor", "claude-completion", "weekly-review"]
        return summary, desc, labels

    summary = f"Weekly Dual-Vendor Gemini and Claude Code Review - {target_domain} ({week_label})"
    desc = (
        f"h2. Mandatory Weekly Dual-Vendor Code & Architecture Review ({week_label})\n"
        f"*Target Subsystem*: `{target_domain}` ({target_path})\n"
        f"*Cadence*: Weekly dual-vendor holistic code & architecture review (REQ-PRO-095 / ATT-8213 / ATT-8426).\n"
        f"*Dual AI Vendors*: Current Top Model of Google Gemini + Current Top Model of Anthropic Claude (REQ-PRO-095.1).\n\n"
        "h3. Review Scope & Execution Protocol\n"
        f"1. Audit full subsystem `{target_domain}` alongside recent commits on develop (not restricted to incremental diffs!).\n"
        "2. Independent blind evaluations by Gemini and Claude covering:\n"
        "   - Concurrency & thread safety (coroutine dispatchers, race conditions)\n"
        "   - Resource leaks (SQLite cursors, broadcast receivers, memory)\n"
        "   - Architectural boundaries, monolith complexity & repository encapsulation\n"
        "   - Defensive error handling and test assertion validity\n"
        "   - Static analysis & Android hygiene: run `./gradlew :app:lintDebug :app:detekt --max-workers=2`, review new findings deliberately, and derive concrete remediation tickets where warranted\n"
        f"   - Scenario-gap diagnostic: run `./gradlew :app:koverXmlReportDebug --max-workers=2` and inspect `{target_domain}` coverage to spot untested real-world edge cases (never write artificial coverage-padding tests)\n"
        "3. Claude Non-Simulation Protocol (ATT-8426, ATT-10095): Antigravity agents running on Google models SHALL NEVER simulate or fabricate Anthropic Claude evaluations. If Anthropic Claude weekly quota is verified at `0%` via `swarm(action=\"models\", all=true)` (ATT-9546 / ATT-10095), Gemini may complete the full review alone and close cleanly by recording `Claude Model: SKIPPED (claude_quota_exhausted)` and `Status: AUDITED_GEMINI_ONLY` in the report and `coverage_matrix.md` (prioritizing this slice on the next cycle once `UNREVIEWED` slices finish). Otherwise, if external Claude API / CLI execution is unavailable without verified `0%` quota exhaustion, mark Claude evaluation as PENDING / EXTERNAL HANDOFF REQUIRED until genuine external review completes.\n"
        f"4. Reconcile findings into docs/engineering/code_reviews/{today_str}_dual_vendor_code_review.md.\n"
        "5. File discovered defects/refactorings as Jira tickets under Epic ATT-232 (or relevant active domain/remediation Epic).\n"
        f"6. Update {target_domain} status in docs/engineering/code_reviews/coverage_matrix.md to AUDITED once both vendor evaluations complete, or AUDITED_GEMINI_ONLY (with `Claude Model: SKIPPED (claude_quota_exhausted)`) when Claude quota is verified at `0%`.\n"
    )
    labels = ["process", "code-review", "dual-vendor", "weekly-review"]
    return summary, desc, labels


def is_weekly_review_overdue(reviews_dir=None, days_threshold=3, repo_root=None):
    """
    REQ-PRO-095.3 / REQ-PRO-095.4 / ATT-8426 / ATT-9567 / ATT-10089:
    Returns True if days_threshold (default 3) or more days have elapsed since the latest
    completed review in docs/engineering/code_reviews/ or if no completed review exists.
    Decoupled from UNREVIEWED status to prevent 9-week release preparation deadlock.
    """
    if repo_root is None:
        repo_root = os.path.dirname(os.path.dirname(os.path.abspath(_facade_file())))
    if reviews_dir is None:
        reviews_dir = os.path.join(repo_root, "docs", "engineering", "code_reviews")

    if not os.path.isdir(reviews_dir):
        return True

    review_files = [
        f for f in os.listdir(reviews_dir)
        if f.endswith("_dual_vendor_code_review.md") and not f.startswith("template_")
    ]
    if not review_files:
        return True

    latest_date = None
    for f in review_files:
        m = re.match(r"^(\d{4}-\d{2}-\d{2})_", f)
        if m:
            try:
                dt = ju.datetime.strptime(m.group(1), "%Y-%m-%d")
                if latest_date is None or dt > latest_date:
                    latest_date = dt
            except Exception as _exc:
                _log_swallowed_exception("weekly_reviews.is_weekly_review_overdue:314", _exc)

    if latest_date is None:
        return True

    elapsed = (ju.datetime.now() - latest_date).days
    return elapsed >= days_threshold


def ensure_weekly_review_ticket(
    role="coordinator",
    force=False,
    claude_completion=None,
    matrix_path=None,
    reviews_dir=None,
    repo_root=None,
):
    """
    REQ-PRO-095.3 / ATT-9567 / ATT-10089 / ATT-10516:
    Ensures one open Weekly Dual-Vendor (or Claude-Completion) Code Review ticket exists
    under Epic ATT-232 when overdue (>= 3 days), ranked at rank-top, pre-populated
    with the next target subsystem. Evaluates local overdue status before querying Jira.
    """
    if not force and not ju.is_weekly_review_overdue(reviews_dir=reviews_dir, repo_root=repo_root):
        print("Weekly Dual-Vendor Code Review is not overdue (< 3 days).")
        return None

    config = ju.get_config(role=role)
    jql = 'project = ATT AND parent = ATT-232 AND status != "Erledigt" AND (summary ~ "Weekly Dual-Vendor" OR summary ~ "Dual-Vendor Code Review") ORDER BY created DESC'
    existing = ju.paged_jql_search(jql, ["summary", "status", "labels"], role=role, config=config)
    for issue in existing:
        summary = issue.get("fields", {}).get("summary", "")
        if "dual-vendor" in summary.lower() and "code review" in summary.lower():
            status = issue.get("fields", {}).get("status", {}).get("name", "Unknown")
            print(f"Weekly Dual-Vendor Code Review ticket already open: {issue['key']} — {summary} [{status}]")
            return issue["key"]

    target_domain, target_path, target_status = ju.get_next_review_subsystem(
        matrix_path=matrix_path,
        repo_root=repo_root,
    )
    matched_row = next(
        (
            r for r in parse_coverage_matrix_rows(matrix_path=matrix_path, repo_root=repo_root)
            if r.get("domain") == target_domain
        ),
        {},
    )
    last_sha = matched_row.get("last_sha")
    last_date = matched_row.get("last_date")
    gemini_model = matched_row.get("gemini_model")
    existing_report = find_existing_code_review_report(
        target_domain,
        last_date=last_date,
        reviews_dir=reviews_dir,
        repo_root=repo_root,
    )

    iso_year, iso_week, _ = ju.datetime.now().isocalendar()
    week_label = f"{iso_year}-KW{iso_week:02d}"
    summary, desc, labels = build_code_review_ticket_payload(
        target_domain=target_domain,
        target_path=target_path,
        target_status=target_status,
        week_label=week_label,
        last_sha=last_sha,
        last_date=last_date,
        gemini_model=gemini_model,
        existing_report=existing_report,
        claude_completion=claude_completion,
    )
    new_key = ju.create_issue(
        summary=summary,
        description=desc,
        issuetype_id="Verbesserung",
        parent_key="ATT-232",
        role=role,
        add_to_sprint=False,
        labels=labels,
        rank_top=True,
        points=2.0,
    )
    mode_tag = "Claude-Completion" if (claude_completion is True or (claude_completion is None and is_claude_completion_eligible_status(target_status))) else "Weekly Dual-Vendor"
    print(f"Created {mode_tag} Code Review ticket {new_key} for {target_domain} ({week_label}) ranked at top of backlog.")
    return new_key


def _summary_matches_review_domain(summary, domain):
    s_lower = str(summary or "").strip().lower()
    d_lower = str(domain or "").strip().lower()
    if not d_lower:
        return False
    return (
        f"- {d_lower} (" in s_lower
        or f": {d_lower} (" in s_lower
        or s_lower.endswith(f"- {d_lower}")
        or s_lower.endswith(f"`{d_lower}`")
    )


def ensure_claude_completion_review_tickets(
    role="coordinator",
    domains=None,
    limit=None,
    dry_run=False,
    rank_top=False,
    matrix_path=None,
    reviews_dir=None,
    repo_root=None,
):
    """
    ATT-10516 (G50-03 / C50-06): Schedule Claude-completion code-review tickets for
    incomplete slices (AUDITED_GEMINI_ONLY and PENDING*) at their recorded SHA without
    re-running Gemini, deduplicating against open Code Review tickets under ATT-232.
    """
    candidates = get_incomplete_claude_review_subsystems(
        matrix_path=matrix_path,
        reviews_dir=reviews_dir,
        repo_root=repo_root,
    )
    if domains:
        wanted = {str(d).strip().lower() for d in domains if str(d).strip()}
        candidates = [c for c in candidates if c.get("domain", "").strip().lower() in wanted]

    config = ju.get_config(role=role)
    jql = 'project = ATT AND parent = ATT-232 AND status != "Erledigt" AND summary ~ "Code Review" ORDER BY created DESC'
    open_issues = ju.paged_jql_search(jql, ["summary", "status", "labels"], role=role, config=config)

    iso_year, iso_week, _ = ju.datetime.now().isocalendar()
    week_label = f"{iso_year}-KW{iso_week:02d}"
    results = []
    created_count = 0

    for entry in candidates:
        domain = entry["domain"]
        existing_issue = next(
            (iss for iss in open_issues if _summary_matches_review_domain((iss.get("fields") or {}).get("summary", ""), domain)),
            None,
        )
        if existing_issue is not None:
            results.append({
                "domain": domain,
                "status": entry["status"],
                "last_sha": entry.get("last_sha"),
                "existing_report": entry.get("existing_report"),
                "ticket_key": existing_issue["key"],
                "action": "existing",
            })
            continue

        if limit is not None and created_count >= limit:
            break

        summary, desc, labels = build_code_review_ticket_payload(
            target_domain=domain,
            target_path=entry["target_path"],
            target_status=entry["status"],
            week_label=week_label,
            last_sha=entry.get("last_sha"),
            last_date=entry.get("last_date"),
            gemini_model=entry.get("gemini_model"),
            existing_report=entry.get("existing_report"),
            claude_completion=True,
        )
        if dry_run:
            results.append({
                "domain": domain,
                "status": entry["status"],
                "last_sha": entry.get("last_sha"),
                "existing_report": entry.get("existing_report"),
                "summary": summary,
                "ticket_key": None,
                "action": "dry_run",
            })
            created_count += 1
            continue

        new_key = ju.create_issue(
            summary=summary,
            description=desc,
            issuetype_id="Verbesserung",
            parent_key="ATT-232",
            role=role,
            add_to_sprint=False,
            labels=labels,
            rank_top=rank_top,
            points=1.0,
            tier="tier-c",
        )
        results.append({
            "domain": domain,
            "status": entry["status"],
            "last_sha": entry.get("last_sha"),
            "existing_report": entry.get("existing_report"),
            "ticket_key": new_key,
            "action": "created",
        })
        created_count += 1

    return results


ALLOWED_POST_HOC_CLAUDE_PLAN_MODELS = frozenset({
    "MODEL_PLACEHOLDER_M402",
    "MODEL_PLACEHOLDER_M405",
    "claude-opus-5-5-high",
    "claude-sonnet-5-5-high",
})
_POST_HOC_QUEUE_STATUS_TOKEN_RE = re.compile(
    r"\b(PENDING|IN_PROGRESS|COMPLETED|DONE|WAIVED)\b",
    re.IGNORECASE,
)


def _default_post_hoc_rereview_queue_path(repo_root=None):
    if repo_root is None:
        try:
            proc = subprocess.run(
                ["git", "rev-parse", "--show-toplevel"],
                capture_output=True,
                text=True,
                timeout=3,
                check=False,
            )
            if proc.returncode == 0 and proc.stdout.strip():
                repo_root = proc.stdout.strip()
        except Exception as _exc:
            _log_swallowed_exception("weekly_reviews._default_post_hoc_rereview_queue_path:541", _exc)
        if repo_root is None:
            repo_root = os.path.dirname(os.path.dirname(os.path.abspath(_facade_file())))
    return os.path.join(repo_root, "docs", "engineering", "qa_audits", "post_hoc_claude_rereview_queue.md")


def _sanitize_rereview_md_cell(text, max_len=140):
    """Sanitize text for single-line Markdown table cells (no pipes or newlines)."""
    cleaned = re.sub(r"[\r\n]+", " ", str(text or ""))
    cleaned = cleaned.replace("|", "/").strip()
    cleaned = re.sub(r"\s+", " ", cleaned)
    if max_len and len(cleaned) > max_len:
        cleaned = cleaned[: max_len - 3].rstrip() + "..."
    return cleaned


def insert_post_hoc_rereview_queue_row_lines(lines, row_line):
    """
    Insert a 7-column forward-cohort queue row into the Forward Cohort table
    (explicitly targeting '## ... Forward Cohort', or the last 7-column '| Priority | Ticket |'
    table before '## Change History', never into an 8-column Backfill table).
    """
    change_hist_idx = len(lines)
    for idx, raw in enumerate(lines):
        if raw.strip().startswith("## Change History"):
            change_hist_idx = idx
            break

    section_indices = []
    for idx in range(change_hist_idx):
        st = lines[idx].strip()
        if st.startswith("## "):
            section_indices.append((idx, st))

    def _find_table_insert_in_slice(start_i, end_i, require_7_col=False):
        header_cols_count = None
        sep_idx = None
        last_data_idx = None
        for idx in range(start_i, end_i):
            st = lines[idx].strip()
            if not st.startswith("|"):
                continue
            cols = [c.strip() for c in st.split("|")[1:-1]]
            if st.startswith("| Priority"):
                header_cols_count = len(cols)
                sep_idx = None
                last_data_idx = None
            elif re.match(r"^\|\s*:?-{3,}", st):
                if header_cols_count is not None:
                    sep_idx = idx
            elif len(cols) >= 5 and re.match(r"^P\d+$", cols[0].strip("` "), re.IGNORECASE):
                if not require_7_col or (header_cols_count == 7 and len(cols) == 7):
                    last_data_idx = idx
        if require_7_col and header_cols_count != 7:
            return None
        if last_data_idx is not None:
            return last_data_idx + 1
        if sep_idx is not None:
            return sep_idx + 1
        return None

    insert_idx = None
    # 1. Prefer explicit '## ... Forward Cohort' section
    for s_pos, (s_idx, s_heading) in enumerate(section_indices):
        if re.search(r"\bForward Cohort\b", s_heading, re.IGNORECASE):
            end_i = section_indices[s_pos + 1][0] if s_pos + 1 < len(section_indices) else change_hist_idx
            insert_idx = _find_table_insert_in_slice(s_idx, end_i, require_7_col=False)
            if insert_idx is not None:
                break

    # 2. Otherwise prefer last 7-column table before Change History
    if insert_idx is None:
        sections_to_scan = [
            (
                section_indices[p][0],
                section_indices[p + 1][0] if p + 1 < len(section_indices) else change_hist_idx,
            )
            for p in range(len(section_indices))
        ] or [(0, change_hist_idx)]
        for start_i, end_i in reversed(sections_to_scan):
            cand = _find_table_insert_in_slice(start_i, end_i, require_7_col=True)
            if cand is not None:
                insert_idx = cand
                break

    # 3. Fallback for minimal single-table test fixtures
    if insert_idx is None:
        insert_idx = _find_table_insert_in_slice(0, change_hist_idx, require_7_col=False)

    if insert_idx is None:
        if change_hist_idx < len(lines):
            insert_idx = change_hist_idx
            if insert_idx > 0 and lines[insert_idx - 1].strip() == "---":
                insert_idx -= 1
        else:
            insert_idx = len(lines)

    return lines[:insert_idx] + [row_line] + lines[insert_idx:]


def append_post_hoc_rereview_queue_row(
    ticket_key,
    summary="",
    labels=None,
    squash_sha="Pending merge",
    resolved_date=None,
    fallback_reason="",
    probe_conv_id=None,
    opus_probe_conv_id=None,
    reviewer_conv_id=None,
    plan_model=None,
    queue_path=None,
    repo_root=None,
    stage_in_git=True,
):
    """
    REQ-PRO-166.4 / ATT-10501: Atomically append (via flock + tempfile + os.replace, idempotent
    per ticket key) and optionally stage in git a P0/P1/P2 row in post_hoc_claude_rereview_queue.md
    for a tier-a same-vendor fallback verdict.
    """
    norm_key = str(ticket_key or "").strip().upper()
    if not norm_key or not re.match(r"^ATT-\d+$", norm_key):
        raise ValueError(f"Invalid Jira ticket key: {ticket_key!r}")

    target_path = queue_path or _default_post_hoc_rereview_queue_path(repo_root=repo_root)
    if not target_path or not os.path.isfile(target_path):
        return {"action": "skipped_missing_queue", "ticket": norm_key, "queue_path": target_path, "staged": False}

    norm_labels = {str(lbl).strip().lower() for lbl in (labels or []) if str(lbl).strip()}
    if "severity-critical" in norm_labels:
        priority = "P0"
        sev_prefix = "`severity-critical`"
    elif "severity-major" in norm_labels:
        priority = "P1"
        sev_prefix = "`severity-major`"
    else:
        priority = "P2"
        sev_prefix = "`tier-a`"

    clean_summary = _sanitize_rereview_md_cell(summary, max_len=140)
    risk_area = f"{sev_prefix} · {clean_summary}" if clean_summary else sev_prefix
    clean_sha = _sanitize_rereview_md_cell(squash_sha or "Pending merge", max_len=40) or "Pending merge"
    clean_date = _sanitize_rereview_md_cell(
        resolved_date or ju.datetime.now(timezone.utc).strftime("%Y-%m-%d"), max_len=24
    )
    clean_reason = _sanitize_rereview_md_cell(fallback_reason or "anthropic_upstream_outage", max_len=64)
    prov_details = []
    if probe_conv_id:
        prov_details.append(f"probe `{_sanitize_rereview_md_cell(probe_conv_id, max_len=48)}`")
    if opus_probe_conv_id:
        prov_details.append(f"opus `{_sanitize_rereview_md_cell(opus_probe_conv_id, max_len=48)}`")
    if reviewer_conv_id:
        prov_details.append(f"rev `{_sanitize_rereview_md_cell(reviewer_conv_id, max_len=48)}`")
    if plan_model:
        prov_details.append(f"`{_sanitize_rereview_md_cell(plan_model, max_len=48)}`")
    reason_cell = f"`{clean_reason}`" + (f" ({', '.join(prov_details)})" if prov_details else "")
    row_line = f"| {priority} | `{norm_key}` | `{clean_sha}` | {clean_date} | {risk_area} | {reason_cell} | `PENDING` |\n"

    lock_key = hashlib.sha256(os.path.realpath(target_path).encode("utf-8")).hexdigest()[:16]
    lock_path = os.path.join(tempfile.gettempdir(), f"att_rereview_queue_{lock_key}.lock")
    action = "appended"
    with open(lock_path, "w", encoding="utf-8") as lock_fh:
        fcntl.flock(lock_fh.fileno(), fcntl.LOCK_EX)
        try:
            existing_rows = parse_post_hoc_rereview_queue_rows(queue_path=target_path)
            existing_match = next((r for r in existing_rows if r["ticket"] == norm_key), None)
            if existing_match is not None:
                action = "already_queued"
                priority = existing_match["priority"]
            else:
                with open(target_path, "r", encoding="utf-8") as fh:
                    lines = fh.readlines()

                new_lines = insert_post_hoc_rereview_queue_row_lines(lines, row_line)
                parent_dir = os.path.dirname(os.path.abspath(target_path))
                tmp_fd, tmp_name = tempfile.mkstemp(prefix=".rereview_q_", suffix=".tmp", dir=parent_dir)
                try:
                    with os.fdopen(tmp_fd, "w", encoding="utf-8") as tf:
                        tf.writelines(new_lines)
                    os.replace(tmp_name, target_path)
                except Exception:
                    try:
                        os.unlink(tmp_name)
                    except OSError as _exc:
                        _log_swallowed_exception("weekly_reviews.append_post_hoc_rereview_queue_row:725", _exc)
                    raise
        finally:
            fcntl.flock(lock_fh.fileno(), fcntl.LOCK_UN)

    staged = False
    if stage_in_git and action == "appended":
        try:
            q_dir = os.path.dirname(os.path.abspath(target_path))
            top_proc = subprocess.run(
                ["git", "-C", q_dir, "rev-parse", "--show-toplevel"],
                capture_output=True,
                text=True,
                timeout=3,
                check=False,
            )
            if top_proc.returncode == 0 and top_proc.stdout.strip():
                top_dir = top_proc.stdout.strip()
                rel = os.path.relpath(os.path.abspath(target_path), os.path.abspath(top_dir))
                if not rel.startswith(".."):
                    add_proc = subprocess.run(
                        ["git", "-C", top_dir, "add", "--", rel],
                        capture_output=True,
                        text=True,
                        timeout=5,
                        check=False,
                    )
                    staged = add_proc.returncode == 0
        except Exception:
            staged = False

    return {
        "action": action,
        "ticket": norm_key,
        "priority": priority,
        "queue_path": target_path,
        "staged": staged,
    }


def parse_post_hoc_rereview_queue_rows(queue_path=None, repo_root=None):
    """
    ATT-10516 (C50-07): Parse rows from docs/engineering/qa_audits/post_hoc_claude_rereview_queue.md
    with priority rank, ticket key, squash SHA, status, and optional completion provenance
    (conv_id, planModel, defects, followup).
    """
    path = queue_path or _default_post_hoc_rereview_queue_path(repo_root=repo_root)
    if not path or not os.path.isfile(path):
        return []

    rows = []
    with open(path, "r", encoding="utf-8") as fh:
        for line_no, raw_line in enumerate(fh, start=1):
            line = raw_line.strip()
            if not line.startswith("|") or line.startswith("| :---"):
                continue
            cols = [c.strip() for c in line.split("|")[1:-1]]
            if len(cols) < 5:
                continue
            prio_m = re.match(r"^P(\d+)$", cols[0].strip("` "), re.IGNORECASE)
            ticket_m = re.match(r"^(ATT-\d+)$", cols[1].strip("` "), re.IGNORECASE)
            if not prio_m or not ticket_m:
                continue

            status_cell = cols[-1]
            status_m = _POST_HOC_QUEUE_STATUS_TOKEN_RE.search(status_cell)
            if not status_m and len(cols) >= 8:
                status_cell = cols[7]
                status_m = _POST_HOC_QUEUE_STATUS_TOKEN_RE.search(status_cell)
            status = status_m.group(1).upper() if status_m else "UNKNOWN"

            meta_blob = " | ".join(cols[7:]) if len(cols) > 7 else status_cell
            conv_m = re.search(r"\bconv_id=([A-Za-z0-9_.:-]+)", meta_blob)
            pm_m = re.search(r"\b(?:planModel|plan_model)=([A-Za-z0-9_.:-]+)", meta_blob)
            defects_m = re.search(r"\b(?:defects|defects_found|findings)=(\d+)", meta_blob)
            followup_m = re.search(r"\bfollowup=([A-Za-z0-9_,-]+)", meta_blob)
            followup_keys = []
            if followup_m and followup_m.group(1).lower() not in ("none", "-"):
                followup_keys = re.findall(r"ATT-\d+", followup_m.group(1), re.IGNORECASE)
            defects_val = int(defects_m.group(1)) if defects_m else (len(followup_keys) if followup_keys else 0)

            rows.append({
                "line_no": line_no,
                "priority": f"P{prio_m.group(1)}",
                "priority_rank": int(prio_m.group(1)),
                "ticket": ticket_m.group(1).upper(),
                "squash_sha": cols[2].strip("` "),
                "resolved": cols[3].strip("` "),
                "summary": cols[4].strip(),
                "reason": cols[5].strip("` ") if len(cols) > 5 else "",
                "status": status,
                "conv_id": conv_m.group(1) if conv_m else None,
                "plan_model": pm_m.group(1) if pm_m else None,
                "defects": defects_val,
                "followups": [k.upper() for k in followup_keys],
            })
    return rows


def get_next_post_hoc_rereview_items(queue_path=None, repo_root=None, limit=None, priority=None):
    """
    ATT-10516 (C50-07): Return PENDING rows from post_hoc_claude_rereview_queue.md ordered
    strictly P0-first (P0 -> P1 -> P2), preserving queue order within each priority tier.
    """
    rows = parse_post_hoc_rereview_queue_rows(queue_path=queue_path, repo_root=repo_root)
    pending = [r for r in rows if r["status"] == "PENDING"]
    if priority:
        wanted_prio = str(priority).strip().upper()
        pending = [r for r in pending if r["priority"] == wanted_prio]
    pending.sort(key=lambda r: (r["priority_rank"], r["line_no"]))
    if limit is not None and limit >= 0:
        return pending[:limit]
    return pending


def record_post_hoc_rereview_completion(
    ticket_key,
    conv_id,
    plan_model,
    defects=0,
    followups=None,
    queue_path=None,
    repo_root=None,
):
    """
    ATT-10516 (C50-07): Update a row in post_hoc_claude_rereview_queue.md from PENDING
    to COMPLETED with verified Anthropic Claude conv_id, planModel, and defect count.
    """
    norm_key = str(ticket_key or "").strip().upper()
    norm_conv = str(conv_id or "").strip()
    norm_model = str(plan_model or "").strip()
    if not norm_key or not re.match(r"^ATT-\d+$", norm_key):
        raise ValueError(f"Invalid Jira ticket key: {ticket_key!r}")
    if not norm_conv:
        raise ValueError("conv_id is required to mark a post-hoc Claude re-review COMPLETED.")
    if norm_model not in ALLOWED_POST_HOC_CLAUDE_PLAN_MODELS:
        raise ValueError(
            f"Invalid Anthropic Claude planModel {plan_model!r}; expected one of {sorted(ALLOWED_POST_HOC_CLAUDE_PLAN_MODELS)}."
        )
    try:
        defects_int = int(defects)
    except (TypeError, ValueError) as exc:
        raise ValueError(f"defects must be a non-negative integer, got {defects!r}") from exc
    if defects_int < 0:
        raise ValueError(f"defects must be >= 0, got {defects_int}")

    followup_list = []
    if followups:
        if isinstance(followups, str):
            followup_list = [k.strip().upper() for k in followups.split(",") if k.strip()]
        else:
            followup_list = [str(k).strip().upper() for k in followups if str(k).strip()]
        if followup_list and defects_int == 0:
            defects_int = len(followup_list)

    path = queue_path or _default_post_hoc_rereview_queue_path(repo_root=repo_root)
    if not path or not os.path.isfile(path):
        raise FileNotFoundError(f"Post-hoc Claude re-review queue file not found: {path}")

    with open(path, "r", encoding="utf-8") as fh:
        lines = fh.readlines()

    meta_parts = [f"`conv_id={norm_conv}`", f"`planModel={norm_model}`", f"`defects={defects_int}`"]
    if followup_list:
        meta_parts.append(f"`followup={','.join(followup_list)}`")
    new_status_cell = f" `COMPLETED` ({', '.join(meta_parts)}) "

    updated = False
    new_lines = []
    for raw_line in lines:
        stripped = raw_line.strip()
        if not updated and stripped.startswith("|") and not stripped.startswith("| :---"):
            parts = raw_line.rstrip("\r\n").split("|")
            if len(parts) >= 9:
                row_ticket = parts[2].strip("` ").upper()
                if row_ticket == norm_key:
                    target_idx = len(parts) - 2
                    if not _POST_HOC_QUEUE_STATUS_TOKEN_RE.search(parts[target_idx]) and _POST_HOC_QUEUE_STATUS_TOKEN_RE.search(parts[8]):
                        target_idx = 8
                    parts[target_idx] = new_status_cell
                    newline = "\n" if raw_line.endswith("\n") else ""
                    new_lines.append("|".join(parts) + newline)
                    updated = True
                    continue
        new_lines.append(raw_line)

    if not updated:
        raise KeyError(f"Ticket {norm_key} not found in {path}")

    with open(path, "w", encoding="utf-8") as fh:
        fh.writelines(new_lines)

    return {
        "ticket": norm_key,
        "status": "COMPLETED",
        "conv_id": norm_conv,
        "plan_model": norm_model,
        "defects": defects_int,
        "followups": followup_list,
        "queue_path": path,
    }


def is_weekly_aspice_audit_overdue(audits_dir=None, days_threshold=5, repo_root=None):
    """
    REQ-PRO-096.3 / REQ-PRO-096.4 / ATT-9567 / ATT-10089:
    Returns True if days_threshold (default 5) or more days have elapsed since the latest
    completed audit in docs/engineering/aspice_audits/ or if no completed audit exists.
    """
    if repo_root is None:
        repo_root = os.path.dirname(os.path.dirname(os.path.abspath(_facade_file())))
    if audits_dir is None:
        audits_dir = os.path.join(repo_root, "docs", "engineering", "aspice_audits")

    if not os.path.isdir(audits_dir):
        return True

    audit_files = [
        f for f in os.listdir(audits_dir)
        if f.endswith("_dual_vendor_aspice_audit.md") and not f.startswith("template_")
    ]
    if not audit_files:
        return True

    latest_date = None
    for f in audit_files:
        m = re.match(r"^(\d{4}-\d{2}-\d{2})_", f)
        if m:
            try:
                dt = ju.datetime.strptime(m.group(1), "%Y-%m-%d")
                if latest_date is None or dt > latest_date:
                    latest_date = dt
            except Exception as _exc:
                _log_swallowed_exception("weekly_reviews.is_weekly_aspice_audit_overdue:958", _exc)

    if latest_date is None:
        return True

    elapsed = (ju.datetime.now() - latest_date).days
    return elapsed >= days_threshold


def ensure_weekly_aspice_audit_ticket(role="coordinator", force=False):
    """
    REQ-PRO-096.3 / ATT-9567 / ATT-10089:
    Ensures one open Weekly Dual-Vendor (Gemini + Claude) ASPICE 4.0 Audit ticket exists
    under Epic ATT-232 when overdue (>= 5 days), ranked at rank-top. Evaluates local overdue
    status before querying Jira.
    """
    if not force and not ju.is_weekly_aspice_audit_overdue():
        print("Weekly Dual-Vendor ASPICE Audit is not overdue (< 5 days).")
        return None

    config = ju.get_config(role=role)
    jql = 'project = ATT AND parent = ATT-232 AND status != "Erledigt" AND (summary ~ "Weekly Dual-Vendor" OR summary ~ "ASPICE 4.0 Audit") ORDER BY created DESC'
    existing = ju.paged_jql_search(jql, ["summary", "status", "labels"], role=role, config=config)
    for issue in existing:
        summary = issue.get("fields", {}).get("summary", "")
        if "dual-vendor" in summary.lower() and "aspice" in summary.lower():
            status = issue.get("fields", {}).get("status", {}).get("name", "Unknown")
            print(f"Weekly Dual-Vendor ASPICE Audit ticket already open: {issue['key']} — {summary} [{status}]")
            return issue["key"]

    iso_year, iso_week, _ = ju.datetime.now().isocalendar()
    week_label = f"{iso_year}-KW{iso_week:02d}"
    week_start_date = ju.datetime.fromisocalendar(iso_year, iso_week, 1).strftime("%Y-%m-%d")
    evidence_target = f"weekly_{iso_year}_KW{iso_week:02d}"
    qa_sample_target = f"weekly_qa_{iso_year}_KW{iso_week:02d}.md"
    summary = f"Weekly Dual-Vendor Gemini and Claude ASPICE 4.0 Cross-Audit ({week_label})"
    desc = (
        f"h2. Mandatory Weekly Dual-Vendor ASPICE 4.0 Cross-Audit ({week_label})\n"
        f"*Cadence*: Weekly dual-vendor ASPICE 4.0 process and evidence cross-audit (REQ-PRO-096 / ATT-8212 / ATT-8426).\n"
        f"*Dual AI Vendors*: Current Top Model of Google Gemini + Current Top Model of Anthropic Claude (REQ-PRO-096.1).\n"
        "*Process Baseline*: `.agents/rules/aspice_governance.md` and Lean AAA v2 tailoring (`ATT-9537` — risk-tiered `tier-a`/`tier-b`/`tier-c` workflows).\n\n"
        "h3. Audit Scope & Protocol (SUP.1.BP1–BP7)\n"
        "1. *Prior-Audit Delta & Deduplication*: Read the latest prior report in `docs/engineering/aspice_audits/` and query open remediation tickets in Jira (`ATT-9494`, `ATT-9537`, `ATT-232`). Report remediation delta (resolved vs. still open) rather than re-filing already-open findings.\n"
        "2. *Lean AAA v2 Compliance (`ATT-9537`)*: Evaluate independent cross-vendor compliance across ASPICE VDA processes (SWE.1–SWE.6, SUP.1, SUP.8, SUP.9, SUP.10, MAN.3) against `.agents/rules/aspice_governance.md`: verify `tier-a` Gate 3 plan reviews, `tools/auto_gate.py` machine gate tables & SHA-256 evidence bundles (`docs/engineering/test_evidence/tickets/<KEY>/`), Stage 6 Cold Reviews, FTPR/escape integrity, role separation, and `docs/engineering/metrics/method_scorecard.jsonl`. Do NOT flag intentionally retired Gate 1/2/4/5 prose subtasks as non-conformances.\n"
        f"3. *Weekly Second-Vendor QA Sample (`ATT-9546`, `ATT-10186`, `Rule 3.5`)*: Cross-check `docs/engineering/qa_audits/{qa_sample_target}` (stratified >= 5%, min 5 tickets across `tier-a`/`tier-b`/`tier-c` + 1 process check audited by Anthropic Claude, or tagged fallback with `quota_probe` & verified `planModel` if quota-exhausted).\n"
        f"4. *Traceability & Retro-Allowlist Verification*: Verify System-to-Software requirements traceability (`SYS.2 <-> SYS.3`), living documentation status parity, and scoped `Rule 2.7` autonomous-close compliance by running `python3 tools/verify_requirement_governance.py --weekly` (evaluating full ISO-week commits and work-product headers cleanly without manual `<week_start>` SHA lookup).\n"
        f"5. *Weekly Kover Snapshot Reuse (`REQ-PRO-136`)*: Reuse `docs/engineering/test_evidence/{evidence_target}.md` & `.json` when already produced by the Weekly Full Test Suite pillar instead of re-running Kover unnecessarily; otherwise run `./gradlew :app:koverXmlReportDebug --max-workers=2` + `python3 tools/generate_test_evidence.py --target {evidence_target}`, verifying meaningful scenario coverage without coverage-padding.\n"
        f"6. *Claude Non-Simulation Protocol & Monday PO Cadence (`ATT-8426`, `ATT-10095`, `REQ-PRO-146`, `Rule 3.5` Pillar 8)*: Antigravity agents running on Google models SHALL NEVER simulate or fabricate Anthropic Claude evaluations (if Claude quota is verified at `0%` via `swarm(action=\"models\", all=true)`, Gemini completes alone recording `Claude Model: SKIPPED (claude_quota_exhausted)` and `Status: AUDITED_GEMINI_ONLY`; otherwise mark `PENDING / EXTERNAL HANDOFF REQUIRED`). Note cadence: weekly testing runs before the ASPICE audit, and the combined `Wochen Review & Retro` + PO Decision Session takes place Monday after ISO week close, so auditors MUST NOT flag the in-progress `{week_label}` as missing in `po_sessions.jsonl`.\n"
        "7. Reconcile findings & delta into `docs/engineering/aspice_audits/<YYYY-MM-DD>_dual_vendor_aspice_audit.md` (using execution date).\n"
        "8. *CL1/CL2 Pragmatism Filter on Ticket Filing (`Rule 3.5`, `ATT-10666`)*: Auto-file net-new Jira tickets (deduplicated against open `ATT-9494` / `ATT-9537` / `ATT-232` / `ATT-10406` tickets) ONLY for (a) real functional/stability/security defects OR (b) hard ASPICE CL1/CL2 compliance blockers (traceability break, bypassed gate/role separation, release-gate integrity flaw). Log non-blocking CL3–CL5 polish, formatting nits, or one-off telemetry tweaks strictly as concise 1-line observations in `Wochen Review & Retro` (escalating to a Jira ticket only upon hitting the `ATT-10410` 3-Strikes threshold).\n"
    )
    new_key = ju.create_issue(
        summary=summary,
        description=desc,
        issuetype_id="Verbesserung",
        parent_key="ATT-232",
        role=role,
        add_to_sprint=False,
        labels=["process", "aspice-audit", "dual-vendor", "weekly-review"],
        rank_top=True,
        points=2.0,
        tier="tier-c",
    )
    print(f"Created Weekly Dual-Vendor ASPICE Audit ticket {new_key} ({week_label}) ranked at top of backlog.")
    return new_key


def _has_new_develop_commits_since(since_dt, repo_root):
    """Checks whether `develop` has commits newer than since_dt (fails open to True when unavailable)."""
    try:
        res = subprocess.run(
            ["git", "rev-list", "--count", f"--since={since_dt.strftime('%Y-%m-%d')}", "develop"],
            cwd=repo_root,
            capture_output=True,
            text=True,
            timeout=10,
        )
        if res.returncode == 0 and res.stdout.strip().isdigit():
            return int(res.stdout.strip()) > 0
    except Exception as _exc:
        _log_swallowed_exception("weekly_reviews._has_new_develop_commits_since:1038", _exc)
    return True


def is_weekly_emulator_sweep_overdue(
    sweeps_dir=None,
    days_threshold=5,
    repo_root=None,
    has_new_commits_fn=None,
):
    """
    REQ-PRO-135.4 / ATT-9567 / ATT-10089:
    Returns True if no sweep report exists in docs/engineering/emulator_sweeps/ or
    days_threshold (default 5) or more days have elapsed since the latest sweep report
    and new develop commits landed.
    """
    if repo_root is None:
        repo_root = os.path.dirname(os.path.dirname(os.path.abspath(_facade_file())))
    if sweeps_dir is None:
        sweeps_dir = os.path.join(repo_root, "docs", "engineering", "emulator_sweeps")

    if not os.path.isdir(sweeps_dir):
        return True

    sweep_files = [
        f for f in os.listdir(sweeps_dir)
        if f.endswith("_sweep.md") and not f.startswith("template_")
    ]
    if not sweep_files:
        return True

    latest_date = None
    for f in sweep_files:
        m = re.match(r"^(\d{4}-\d{2}-\d{2})_", f)
        if m:
            try:
                dt = ju.datetime.strptime(m.group(1), "%Y-%m-%d")
                if latest_date is None or dt > latest_date:
                    latest_date = dt
            except Exception as _exc:
                _log_swallowed_exception("weekly_reviews.is_weekly_emulator_sweep_overdue:1078", _exc)

    if latest_date is None:
        return True

    elapsed = (ju.datetime.now() - latest_date).days
    if elapsed < days_threshold:
        return False

    commits_checker = has_new_commits_fn or _has_new_develop_commits_since
    return bool(commits_checker(latest_date, repo_root))


def ensure_weekly_emulator_sweep_ticket(role="coordinator", force=False):
    """
    REQ-PRO-135.4 / ATT-8222 / ATT-9567 / ATT-10089:
    Ensures one open Weekly Multi-OS & 9-Language Emulator UI Verification Sweep ticket exists
    under Epic ATT-232 when overdue (>= 5 days with develop commits), ranked at rank-top.
    Evaluates local overdue status before querying Jira.
    """
    if not force and not ju.is_weekly_emulator_sweep_overdue():
        print("Weekly Multi-OS & 9-Language Emulator Sweep is not overdue (< 5 days or no new develop commits).")
        return None

    config = ju.get_config(role=role)
    jql = 'project = ATT AND parent = ATT-232 AND status != "Erledigt" AND (summary ~ "Multi-OS & 9-Language" OR summary ~ "Emulator UI Verification Sweep") ORDER BY created DESC'
    existing = ju.paged_jql_search(jql, ["summary", "status", "labels"], role=role, config=config)
    for issue in existing:
        summary = issue.get("fields", {}).get("summary", "")
        lowered = summary.lower()
        if "emulator" in lowered and "sweep" in lowered:
            status = issue.get("fields", {}).get("status", {}).get("name", "Unknown")
            print(f"Weekly Multi-OS & 9-Language Emulator Sweep ticket already open: {issue['key']} — {summary} [{status}]")
            return issue["key"]

    iso_year, iso_week, _ = ju.datetime.now().isocalendar()
    week_label = f"{iso_year}-KW{iso_week:02d}"
    summary = f"Weekly Multi-OS & 9-Language Emulator UI Verification Sweep ({week_label})"
    desc = (
        f"h2. Mandatory Weekly Multi-OS & 9-Language Emulator UI Verification Sweep ({week_label})\n"
        f"*Cadence*: Weekly serial Multi-OS, >= 28-state multi-screen/dark-mode & 9-locale emulator verification (REQ-PRO-135 / ATT-8222, ATT-10130).\n\n"
        "h3. Execution Protocol (REQ-TST-004 Emulator-Only)\n"
        "1. Run `python3 device_testing/agent_emulator.py check-api26-30` and execute the `minSdk=26` (API 26-30) Robolectric permission/runtime boundary matrix: "
        "`./gradlew :app:testDebugUnitTest --rerun --tests com.atrainingtracker.trainingtracker.Api26To30PermissionBoundaryMatrixTest`.\n"
        "2. Run `python3 device_testing/run_multi_os_emulator_sweep.py` (with automatic pre-test ANR/pm-clear hygiene) serially across configured Android API levels "
        "(prioritizing API 26-30 AVDs when installed), all 9 supported locales (`en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`), and the `>= 28`-state "
        "multi-screen / scrolled-card / dark-mode sweep (Start screen, Navigation Drawer, HRV, Morning HRV, Settings, Display, Zones).\n"
        "3. Run the full instrumented `androidTest` suite on `emulator-5554` with pre-test hygiene via "
        "`python3 device_testing/agent_emulator.py exec --ensure --pre-test-hygiene -- ./gradlew connectedDebugAndroidTest` "
        "(Golden E2E workout, lifecycle resilience, deep multi-locale Compose sub-screens/dialogs/landscape, REQ-TST-005).\n"
        "4. Bundle and SHA-256 hash `connectedDebugAndroidTest` JUnit XMLs into `junit_summary.json` / `android_test_junit_summary.json` and `manifest.json` via "
        "`python3 tools/auto_gate.py --ticket <KEY> --tier tier-b --base <SPRINT_BRANCH> --write-bundle --android-test-results-dir app/build/outputs/androidTest-results/connected --advance-jira`.\n"
        "5. Verify zero `FATAL EXCEPTION` / `ANR` / `IllegalFormat*` crashes in `logcat` and zero clipped/overlapping `uiautomator dump` bounds.\n"
        f"6. Archive sweep report & screenshots under `docs/engineering/emulator_sweeps/{ju.datetime.now().strftime('%Y-%m-%d')}_sweep.md`.\n"
        "7. File any discovered UI, OS-level, or localization defects as Backlog Bugs under Epic ATT-232 (or relevant active domain Epic).\n"
    )
    new_key = ju.create_issue(
        summary=summary,
        description=desc,
        issuetype_id="Verbesserung",
        parent_key="ATT-232",
        role=role,
        add_to_sprint=False,
        labels=["process", "emulator-sweep", "localization", "weekly-review"],
        rank_top=True,
        points=2.0,
    )
    print(f"Created Weekly Multi-OS & 9-Language Emulator Sweep ticket {new_key} ({week_label}) ranked at top of backlog.")
    return new_key


def _parse_weekly_test_evidence_timestamp(file_path):
    """
    Extract a naive local datetime from a weekly test evidence file
    (docs/engineering/test_evidence/weekly_*.md or .json):
      1. Leading YYYY-MM-DD in filename (e.g., weekly_2026-11-21.md)
      2. Embedded JSON "timestamp" field or Markdown "**Timestamp**: `...`" line
      3. Filesystem mtime fallback
    """
    fname = os.path.basename(file_path)
    m_fname = re.match(r"^weekly_(\d{4}-\d{2}-\d{2})(?:\b|_|\.)", fname)
    if m_fname:
        try:
            return ju.datetime.strptime(m_fname.group(1), "%Y-%m-%d")
        except Exception as _exc:
            _log_swallowed_exception("weekly_reviews._parse_weekly_test_evidence_timestamp:1163", _exc)

    def _normalize_iso(raw_ts):
        dt = ju.datetime.fromisoformat(raw_ts.strip().replace("Z", "+00:00"))
        if dt.tzinfo is not None:
            dt = dt.astimezone().replace(tzinfo=None)
        return dt

    try:
        with open(file_path, "r", encoding="utf-8", errors="replace") as fh:
            if fname.endswith(".json"):
                data = json.load(fh)
                raw_ts = data.get("timestamp") if isinstance(data, dict) else None
                if isinstance(raw_ts, str) and raw_ts.strip():
                    return _normalize_iso(raw_ts)
            else:
                head = fh.read(4096)
                m_ts = re.search(
                    r"(?:\*\*Timestamp\*\*\s*:\s*`?|\"timestamp\"\s*:\s*\")(\d{4}-\d{2}-\d{2}T[0-9:.+\-Z]+)",
                    head,
                )
                if m_ts:
                    return _normalize_iso(m_ts.group(1))
                m_date = re.search(
                    r"\*\*Timestamp\*\*\s*:\s*`?(\d{4}-\d{2}-\d{2})\b",
                    head,
                )
                if m_date:
                    return ju.datetime.strptime(m_date.group(1), "%Y-%m-%d")
    except Exception as _exc:
        _log_swallowed_exception("weekly_reviews._parse_weekly_test_evidence_timestamp:1193", _exc)

    try:
        return ju.datetime.fromtimestamp(os.path.getmtime(file_path))
    except Exception:
        return None


def is_weekly_full_test_suite_overdue(
    evidence_dir=None,
    days_threshold=5,
    repo_root=None,
    has_new_commits_fn=None,
):
    """
    REQ-PRO-136.1 / ATT-9567 / ATT-10089:
    Returns True if no weekly full test suite evidence exists in docs/engineering/test_evidence/
    (weekly_*.md / weekly_*.json) or days_threshold (default 5) or more days have elapsed since
    the latest weekly evidence timestamp and new develop commits landed.
    """
    if repo_root is None:
        repo_root = os.path.dirname(os.path.dirname(os.path.abspath(_facade_file())))
    if evidence_dir is None:
        evidence_dir = os.path.join(repo_root, "docs", "engineering", "test_evidence")

    if not os.path.isdir(evidence_dir):
        return True

    evidence_files = [
        f for f in os.listdir(evidence_dir)
        if f.startswith("weekly_")
        and (f.endswith(".md") or f.endswith(".json"))
        and not f.endswith(".manifest.json")
        and not f.startswith("template_")
    ]
    if not evidence_files:
        return True

    latest_date = None
    for f in evidence_files:
        dt = _parse_weekly_test_evidence_timestamp(os.path.join(evidence_dir, f))
        if dt is not None and (latest_date is None or dt > latest_date):
            latest_date = dt

    if latest_date is None:
        return True

    elapsed = (ju.datetime.now() - latest_date).days
    if elapsed < days_threshold:
        return False

    commits_checker = has_new_commits_fn or _has_new_develop_commits_since
    return bool(commits_checker(latest_date, repo_root))


def ensure_weekly_full_test_suite_ticket(role="coordinator", force=False):
    """
    REQ-PRO-136.2 / ATT-9567 / ATT-10089:
    Ensures one open Weekly Full Test Suite, Static Analysis & Finding Remediation ticket
    exists under Epic ATT-232 when overdue (>= 5 days with develop commits), ranked at
    rank-top. Evaluates local overdue status before querying Jira.
    """
    if not force and not ju.is_weekly_full_test_suite_overdue():
        print("Weekly Full Test Suite is not overdue (< 5 days or no new develop commits).")
        return None

    config = ju.get_config(role=role)
    jql = (
        'project = ATT AND parent = ATT-232 AND status != "Erledigt" '
        'AND (labels = "weekly-test-suite" OR summary ~ "Weekly Full Test Suite") '
        'ORDER BY created DESC'
    )
    existing = ju.paged_jql_search(jql, ["summary", "status", "labels"], role=role, config=config)
    for issue in existing:
        fields = issue.get("fields", {}) or {}
        summary = fields.get("summary", "")
        labels = [str(lbl).lower() for lbl in (fields.get("labels") or [])]
        if "weekly-test-suite" in labels or (
            "weekly" in summary.lower() and "full test suite" in summary.lower()
        ):
            status = fields.get("status", {}).get("name", "Unknown")
            print(f"Weekly Full Test Suite ticket already open: {issue['key']} — {summary} [{status}]")
            return issue["key"]

    iso_year, iso_week, _ = ju.datetime.now().isocalendar()
    week_label = f"{iso_year}-KW{iso_week:02d}"
    evidence_target = f"weekly_{iso_year}_KW{iso_week:02d}"
    summary = f"Weekly Full Test Suite, Static Analysis & Finding Remediation ({week_label})"
    desc = (
        f"h2. Weekly Full Test Suite Execution & Finding Remediation ({week_label})\n"
        f"*Cadence*: Weekly full-suite verification per ASPICE Governance Rule 7.5 & Rule 3.5 (REQ-PRO-136 / ATT-9567).\n\n"
        "h3. Scope & Execution Steps\n"
        "1. *Full Android Unit Test Suite*: Run `./gradlew :app:testDebugUnitTest --rerun --max-workers=2` on current `develop` (do NOT use `--rerun-tasks`).\n"
        "2. *Full On-Device Instrumented Suite (REQ-TST-005)*: Run `python3 device_testing/agent_emulator.py exec --ensure -- ./gradlew connectedDebugAndroidTest` on `emulator-5554` (kept out of daily Schicht Tier-1 loops per Rule 7.5).\n"
        "3. *Static Analysis & Hygiene*: Run `./gradlew :app:lintDebug :app:detekt --max-workers=2` and check against configured baselines (`python3 tools/check_static_analysis_baselines.py`).\n"
        "4. *Coverage Snapshot (Scenario-Gap Diagnostic)*: Run `./gradlew :app:koverXmlReportDebug --max-workers=2` (use strictly to identify untested real-world edge cases; never add trivial coverage-padding tests).\n"
        "5. *Governance, Tooling & Safety Checks*: Run `python3 tools/verify_requirement_governance.py`, Python tool & simulator test suites (`python3 -m unittest discover -s tools -p 'test_*.py'` and `python3 -m unittest discover -s device_testing -p 'test_*.py'`), and safety linters (`lint_cursor_safety.py`, `lint_lifecycle_safety.py`, `lint_safe_enum.py`, `check_secrets_hygiene.py`).\n"
        f"6. *Archive Evidence (Before Any Targeted Re-Runs)*: Preserve/archive the full unmodified test & Kover evidence snapshot (`python3 tools/generate_test_evidence.py --target {evidence_target}`) *before* any targeted re-runs overwrite `app/build/test-results/testDebugUnitTest/`.\n"
        "7. *Fix & Triage Findings*:\n"
        "   - Fix small, localized regressions, failing tests, or new lint/detekt findings directly in this ticket (with clean root-cause verification — no silent test weakening or ignored flakes).\n"
        "   - File separate structured Jira Bug tickets (under the appropriate domain Epic) for any large/out-of-scope defects or systemic flaky tests that should not block closing this weekly verification.\n"
        "8. *Rollup*: Post a concise summary of results, fixes, and filed follow-up bugs to the rolling `Wochen Review & Retro` ticket.\n\n"
        "h3. Acceptance Criteria\n"
        "* Full `:app:testDebugUnitTest`, `:app:lintDebug`, `:app:detekt`, `:app:koverXmlReportDebug`, `verify_requirement_governance.py`, `tools/test_*.py`, and `device_testing/test_*.py` executed cleanly on `develop`.\n"
        f"* Authentic full-suite + Kover test evidence archived under `docs/engineering/test_evidence/{evidence_target}.md` & `.json` without truncation from targeted re-runs.\n"
        "* All discovered test failures, flaky tests, and new static-analysis findings are either fixed and verified or tracked as separate prioritized Jira Bug tickets, with summary posted to `Wochen Review & Retro`.\n"
    )
    new_key = ju.create_issue(
        summary=summary,
        description=desc,
        issuetype_id="Verbesserung",
        parent_key="ATT-232",
        role=role,
        add_to_sprint=False,
        priority="High",
        labels=["process", "verification", "weekly-test-suite", "weekly-review", "tier-c"],
        rank_top=True,
        points=3.0,
    )
    print(f"Created Weekly Full Test Suite ticket {new_key} ({week_label}) ranked at top of backlog.")
    return new_key

