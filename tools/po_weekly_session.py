#!/usr/bin/env python3
"""
Weekly PO Decision Session Digest & Signed Baseline CLI (ATT-9545; Lean AAA v2).

Replaces unsustainable per-Schicht Layer-4 human checkpoints with one prepared
30-60 minute weekly PO decision session:
  - generate-digest: builds docs/engineering/reviews/po_digest_<WEEK>.md
  - record-session: records authentic Human-Approved baseline (with optional annotated git tag
    and Wochen Review & Retro comment) OR truthful 'PO session not performed' deviation
    (never synthesizing approval).
"""

import argparse
import datetime as dt
import json
import math
import os
import random
import re
import subprocess
import sys
import tempfile

TOOLS_DIR = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.abspath(os.path.join(TOOLS_DIR, ".."))
if TOOLS_DIR not in sys.path:
    sys.path.insert(0, TOOLS_DIR)

import method_scorecard
import verify_requirement_governance

DEFAULT_PO_SESSIONS_PATH = os.path.join(REPO_ROOT, "docs", "engineering", "reviews", "po_sessions.jsonl")
DEFAULT_REVIEWS_DIR = os.path.join(REPO_ROOT, "docs", "engineering", "reviews")
REQ_HEADING_RE = re.compile(r"^\+\s*#{2,4}\s+((?:SYS)?REQ-[A-Z0-9._-]+:.*)$", re.MULTILINE)
TICKET_KEY_RE = re.compile(r"\b(ATT-\d+)\b")
HEX_SHA_RE = re.compile(r"^[0-9a-fA-F]{7,40}$")


def load_po_sessions(jsonl_path=DEFAULT_PO_SESSIONS_PATH):
    if not os.path.isfile(jsonl_path):
        return []
    rows = []
    with open(jsonl_path, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line:
                rows.append(json.loads(line))
    return rows


def resolve_latest_po_sessions_by_week(rows):
    """Resolves the latest chronologically appended row per iso_week."""
    latest = {}
    for r in rows or ():
        if isinstance(r, dict) and r.get("iso_week"):
            latest[str(r.get("iso_week")).strip()] = r
    return latest


def save_po_session_record(record, jsonl_path=DEFAULT_PO_SESSIONS_PATH):
    """Appends record atomically preserving prior bytes verbatim (REQ-PRO-165.2); safe for bare relative paths."""
    abs_path = os.path.abspath(jsonl_path)
    parent_dir = os.path.dirname(abs_path)
    os.makedirs(parent_dir, exist_ok=True)
    existing_bytes = b""
    if os.path.isfile(abs_path):
        with open(abs_path, "rb") as rf:
            existing_bytes = rf.read()
    prev = resolve_latest_po_sessions_by_week(load_po_sessions(abs_path)).get(str(record.get("iso_week") or "").strip())
    if prev is not None:
        if "supersedes_recorded_at" not in record and prev.get("recorded_at") is not None:
            record["supersedes_recorded_at"] = prev.get("recorded_at")
        if "supersedes_status" not in record and prev.get("status") is not None:
            record["supersedes_status"] = prev.get("status")
    prefix = existing_bytes + (b"\n" if existing_bytes and not existing_bytes.endswith(b"\n") else b"")
    new_line = (json.dumps(record, sort_keys=True) + "\n").encode("utf-8")
    tmp_path = None
    try:
        with tempfile.NamedTemporaryFile(dir=parent_dir, delete=False, prefix=".po_sessions.", suffix=".tmp") as tf:
            tmp_path = tf.name
            if prefix:
                tf.write(prefix)
            tf.write(new_line)
            tf.flush()
            os.fsync(tf.fileno())
        os.replace(tmp_path, abs_path)
        tmp_path = None
    finally:
        if tmp_path and os.path.exists(tmp_path):
            try:
                os.unlink(tmp_path)
            except OSError:
                pass
    return jsonl_path


def get_last_approved_baseline_sha(jsonl_path=DEFAULT_PO_SESSIONS_PATH, fallback_sha="508e528d"):
    latest_by_week = resolve_latest_po_sessions_by_week(load_po_sessions(jsonl_path))
    approved = [r for r in latest_by_week.values() if r.get("status") == "APPROVED" and r.get("baseline_sha")]
    if not approved:
        return fallback_sha
    approved.sort(key=lambda r: r.get("iso_week", ""))
    return approved[-1]["baseline_sha"]


def _git_output(args, repo_root=REPO_ROOT):
    try:
        return subprocess.check_output(["git", "-C", repo_root] + args, text=True, stderr=subprocess.DEVNULL)
    except Exception:
        return ""


def collect_req_diff_headings(base_sha, target_ref="develop", repo_root=REPO_ROOT):
    diff = _git_output(
        ["diff", "--unified=0", f"{base_sha}..{target_ref}", "--", "docs/requirements/", "docs/system/"],
        repo_root=repo_root,
    )
    headings = sorted(set(m.group(1).strip() for m in REQ_HEADING_RE.finditer(diff)))
    return headings


def collect_release_plan_diff(base_sha, target_ref="develop", repo_root=REPO_ROOT):
    return _git_output(
        ["diff", "--stat", f"{base_sha}..{target_ref}", "--", "docs/management/release_plan.md"],
        repo_root=repo_root,
    ).strip()


def collect_governed_doc_deltas(base_sha, target_ref="develop", repo_root=REPO_ROOT):
    """
    Collects governed DOC-* work products carrying working-tip deltas relative to
    base_sha or their own Last-Approved-Baseline SHA (ATT-9901).
    """
    governed = verify_requirement_governance.discover_governed_work_products(repo_root=repo_root)
    if not governed:
        return []

    changed_out = _git_output(
        ["diff", "--name-only", f"{base_sha}..{target_ref}"],
        repo_root=repo_root,
    )
    changed_in_window = {line.strip().replace("\\", "/") for line in changed_out.splitlines() if line.strip()}

    deltas = []
    for rel_path in governed:
        text = _git_output(["show", f"{target_ref}:{rel_path}"], repo_root=repo_root)
        if not text:
            abs_path = os.path.join(repo_root, rel_path)
            if os.path.isfile(abs_path):
                with open(abs_path, "r", encoding="utf-8") as fh:
                    text = fh.read()
        if not text:
            continue

        hdr = verify_requirement_governance.parse_work_product_header(text)
        tip_parsed = verify_requirement_governance.parse_working_tip_state(hdr.get("working_tip_state"))
        has_tip_delta = bool(tip_parsed and tip_parsed[0] != "Clean")
        in_window = rel_path in changed_in_window

        changed_since_baseline = False
        parsed_baseline = verify_requirement_governance.parse_last_approved_baseline(
            hdr.get("last_approved_baseline")
        )
        if parsed_baseline:
            rc = subprocess.call(
                ["git", "-C", repo_root, "diff", "--quiet", f"{parsed_baseline[1]}..{target_ref}", "--", rel_path],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
            if rc == 1:
                changed_since_baseline = True

        if has_tip_delta or in_window or changed_since_baseline:
            deltas.append({
                "path": rel_path,
                "document_id": hdr.get("document_id"),
                "version": hdr.get("version"),
                "status": hdr.get("status"),
                "last_approved_baseline": hdr.get("last_approved_baseline"),
                "working_tip_state": hdr.get("working_tip_state"),
                "changed_in_window": in_window,
                "changed_since_baseline": changed_since_baseline,
            })
    return deltas


def sample_accepted_tickets(base_sha, target_ref="develop", repo_root=REPO_ROOT, sample_count=2, seed=None):
    log_out = _git_output(
        ["log", "--no-merges", "--format=%h %s", f"{base_sha}..{target_ref}"],
        repo_root=repo_root,
    )
    tickets = []
    seen = set()
    for line in log_out.splitlines():
        m = TICKET_KEY_RE.search(line)
        if not m:
            continue
        key = m.group(1)
        if key in seen:
            continue
        seen.add(key)
        sha = line.split(" ", 1)[0]
        summary = line.split(" ", 1)[1] if " " in line else ""
        bundle_rel = os.path.join("docs", "engineering", "test_evidence", "tickets", key)
        doc_rel = os.path.join("docs", "engineering", "tickets", f"{key}.md")
        tickets.append({
            "key": key,
            "commit_sha": sha,
            "summary": summary,
            "evidence_bundle": bundle_rel if os.path.isdir(os.path.join(repo_root, bundle_rel)) else None,
            "ticket_doc": doc_rel if os.path.isfile(os.path.join(repo_root, doc_rel)) else None,
        })
    rng = random.Random(seed)
    if len(tickets) <= sample_count:
        return tickets
    return rng.sample(tickets, sample_count)


def collect_open_review_deviations(
    po_sessions_path=DEFAULT_PO_SESSIONS_PATH,
    reviews_dir=DEFAULT_REVIEWS_DIR,
    today=None,
    async_active_weeks=None,
):
    """
    Collects all open weekly PO review deviations (ATT-9516 / AC 3, refined by ATT-10665 / REQ-PRO-190)
    via the shared canonical implementation in verify_requirement_governance.collect_open_po_session_deviations.
    """
    return verify_requirement_governance.collect_open_po_session_deviations(
        po_sessions_path=po_sessions_path,
        reviews_dir=reviews_dir,
        today=today,
        async_active_weeks=async_active_weeks,
    )


def _parse_iso_date_strict(val, field_name="date"):
    if isinstance(val, dt.datetime):
        return val.date()
    if isinstance(val, dt.date):
        return val
    s = str(val or "").strip()
    if not re.match(r"^\d{4}-\d{2}-\d{2}$", s):
        raise ValueError(f"Invalid {field_name} '{val}' (expected YYYY-MM-DD).")
    try:
        return dt.date.fromisoformat(s)
    except ValueError as exc:
        raise ValueError(f"Invalid {field_name} '{val}': {exc}") from exc


def parse_po_absence_windows(rows):
    """Delegates append-only PLANNED_ABSENCE window resolution to verify_requirement_governance."""
    return verify_requirement_governance.parse_po_absence_windows(rows)


def get_active_po_absence(target_date=None, po_sessions_path=DEFAULT_PO_SESSIONS_PATH):
    """Returns the effective PLANNED_ABSENCE window covering target_date (default today), or None (REQ-PRO-190.2)."""
    ref_date = _parse_iso_date_strict(target_date, "target_date") if target_date is not None else dt.date.today()
    windows = parse_po_absence_windows(load_po_sessions(po_sessions_path))
    matched = None
    for win in windows:
        sd = _parse_iso_date_strict(win["start_date"], "start_date")
        ed = _parse_iso_date_strict(win["end_date"], "end_date")
        if sd <= ref_date <= ed:
            matched = win
    return matched


def get_po_absence_for_iso_week(iso_week, po_sessions_path=DEFAULT_PO_SESSIONS_PATH):
    """Returns the effective PLANNED_ABSENCE window overlapping iso_week (YYYY-KWww), or None (REQ-PRO-190.2)."""
    week_label, start_date, end_date = method_scorecard.parse_iso_week(iso_week)
    rows = load_po_sessions(po_sessions_path)
    windows = parse_po_absence_windows(rows)
    for win in reversed(windows):
        sd = _parse_iso_date_strict(win["start_date"], "start_date")
        ed = _parse_iso_date_strict(win["end_date"], "end_date")
        if sd <= end_date and ed >= start_date:
            return win
    latest = resolve_latest_po_sessions_by_week(rows).get(week_label)
    if latest and str(latest.get("status") or "").strip().upper() == "PLANNED_ABSENCE":
        return {
            "start_date": latest.get("start_date") or start_date.isoformat(),
            "end_date": latest.get("end_date") or end_date.isoformat(),
            "note": str(latest.get("note") or latest.get("notes") or "").strip(),
            "recorded_at": latest.get("recorded_at"),
        }
    return None


def _iso_weeks_in_date_range(start_d, end_d):
    weeks = []
    seen = set()
    cur = start_d
    while cur <= end_d:
        y, w, _ = cur.isocalendar()
        lbl = f"{y}-KW{w:02d}"
        if lbl not in seen:
            seen.add(lbl)
            weeks.append(lbl)
        cur += dt.timedelta(days=1)
    return weeks


def set_po_away_window(start_date, end_date, note="", po_sessions_path=DEFAULT_PO_SESSIONS_PATH):
    """Appends a truthful PLANNED_ABSENCE (PO_AWAY) window to po_sessions.jsonl with zero synthetic approval (REQ-PRO-190.2)."""
    sd = _parse_iso_date_strict(start_date, "start_date")
    ed = _parse_iso_date_strict(end_date, "end_date")
    if sd > ed:
        raise ValueError(f"start_date '{sd.isoformat()}' must be <= end_date '{ed.isoformat()}'.")
    recorded_at = dt.datetime.now(dt.timezone.utc).isoformat()
    record = {
        "schema_version": "1.0.0",
        "record_type": "po_away",
        "iso_week": None,
        "iso_weeks": _iso_weeks_in_date_range(sd, ed),
        "status": "PLANNED_ABSENCE",
        "start_date": sd.isoformat(),
        "end_date": ed.isoformat(),
        "note": str(note or "").strip(),
        "approver": None,
        "baseline_sha": None,
        "minutes": None,
        "human_approved_trailer": None,
        "deviation": None,
        "recorded_at": recorded_at,
    }
    save_po_session_record(record, po_sessions_path)
    return record


def clear_po_away_window(effective_date=None, note="", po_sessions_path=DEFAULT_PO_SESSIONS_PATH):
    """Appends a truthful PLANNED_ABSENCE_CLEARED event capping active PO_AWAY windows from effective_date onward (REQ-PRO-190.2)."""
    cd = _parse_iso_date_strict(effective_date, "effective_date") if effective_date is not None else dt.date.today()
    recorded_at = dt.datetime.now(dt.timezone.utc).isoformat()
    record = {
        "schema_version": "1.0.0",
        "record_type": "po_away",
        "iso_week": None,
        "status": "PLANNED_ABSENCE_CLEARED",
        "cleared_date": cd.isoformat(),
        "note": str(note or "").strip(),
        "approver": None,
        "baseline_sha": None,
        "minutes": None,
        "human_approved_trailer": None,
        "deviation": None,
        "recorded_at": recorded_at,
    }
    save_po_session_record(record, po_sessions_path)
    return record


def record_async_po_oversight(
    iso_week,
    accepted_count,
    ticket_keys=None,
    notes="",
    po_sessions_path=DEFAULT_PO_SESSIONS_PATH,
):
    """Appends truthful ASYNC_ACTIVE SUP.10 oversight record (zero synthetic approval; refuses overwriting APPROVED) (REQ-PRO-190.1)."""
    week_label, _, _ = method_scorecard.parse_iso_week(iso_week)
    if isinstance(accepted_count, bool) or not isinstance(accepted_count, int) or accepted_count < 1:
        raise ValueError("accepted_count must be an integer >= 1 to record ASYNC_ACTIVE PO oversight.")
    latest = resolve_latest_po_sessions_by_week(load_po_sessions(po_sessions_path)).get(week_label)
    if latest is not None and str(latest.get("status") or "").strip().upper() == "APPROVED":
        raise ValueError(
            f"Refusing to append ASYNC_ACTIVE over existing APPROVED PO session for {week_label}."
        )
    keys = [str(k).strip().upper() for k in (ticket_keys or []) if str(k).strip()]
    recorded_at = dt.datetime.now(dt.timezone.utc).isoformat()
    record = {
        "schema_version": "1.0.0",
        "iso_week": week_label,
        "status": "ASYNC_ACTIVE",
        "async_accepted_count": accepted_count,
        "async_ticket_keys": keys,
        "approver": None,
        "baseline_sha": None,
        "minutes": None,
        "human_approved_trailer": None,
        "deviation": None,
        "notes": notes or f"Active async SUP.10 PO oversight via {accepted_count} Jira acceptance(s) with PO comment (no synthetic baseline approval).",
        "recorded_at": recorded_at,
    }
    save_po_session_record(record, po_sessions_path)
    return record


PO_AGENDA_MARKERS = (
    "[PO-AGENDA]",
    "PO Decision Session Agenda Item",
    "PO Session Agenda Note",
    "PO Process Note",
    "PO Review Follow-Up",
    "PO Review Note",
    "Agenda Item Added",
)
_PO_AGENDA_SKIP_PREFIXES = (
    "[Schicht-Scorecard-Rollup:",
    "[Schicht-Retro-Rollup:",
    "[Schicht-Handoff:",
    "### Weekly Method Scorecard",
    "### V5.0.0 Release Burn-Up",
    "*Weekly PO Decision Session Approved",
)


def extract_po_agenda_items_from_comments(comments):
    """Extract canonical [PO-AGENDA] and PO note items from rolling Wochen Review & Retro comments (ATT-10812)."""
    items = []
    for c in (comments or []):
        raw_body = c.get("body", "") if isinstance(c, dict) else str(c)
        if isinstance(raw_body, dict):
            try:
                import jira_util as ju
                body = ju.extract_text_from_comment_body(raw_body)
            except Exception:
                body = str(raw_body)
        else:
            body = str(raw_body or "")
        lines = [ln.strip() for ln in body.splitlines() if ln.strip() and not ln.strip().startswith("[Automated")]
        if not lines:
            continue
        header_probe = "\n".join(lines[:3])
        if any(skip in header_probe for skip in _PO_AGENDA_SKIP_PREFIXES):
            continue
        if any(marker.lower() in body.lower() for marker in PO_AGENDA_MARKERS):
            created = str((c.get("created") or "")[:10]) if isinstance(c, dict) else ""
            title = lines[0].lstrip("#*h1234. ").strip()
            if len(title) > 140:
                title = title[:137] + "..."
            items.append({"date": created or "n/a", "title": title})
    return items


def collect_po_agenda_items(iso_week, query_jira=False, comments=None):
    """Fetch and extract PO agenda items for iso_week from Jira rolling Wochen Review & Retro (ATT-10812)."""
    if comments is not None:
        return extract_po_agenda_items_from_comments(comments)
    if not query_jira:
        return []
    try:
        import jira_util as ju
        weekly_key = ju.find_weekly_retro_ticket(iso_week, role="coordinator")
        if not weekly_key:
            return []
        config = ju.get_config(role="coordinator")
        base = config["JIRA_URL"].rstrip("/")
        fetched = []
        start = 0
        while True:
            res = ju.jira_request(
                f"{base}/rest/api/2/issue/{weekly_key}/comment?startAt={start}&maxResults=100",
                role="coordinator",
            )
            batch = (res or {}).get("comments") or []
            fetched.extend(batch)
            if len(fetched) >= (res or {}).get("total", 0) or not batch:
                break
            start += len(batch)
        return extract_po_agenda_items_from_comments(fetched)
    except Exception:
        return []


def generate_weekly_digest(
    iso_week,
    repo_root=REPO_ROOT,
    target_ref="develop",
    base_sha=None,
    po_sessions_path=DEFAULT_PO_SESSIONS_PATH,
    out_dir=DEFAULT_REVIEWS_DIR,
    query_jira=False,
    seed=None,
):
    week_label, start_date, end_date = method_scorecard.parse_iso_week(iso_week)
    resolved_base = base_sha or get_last_approved_baseline_sha(po_sessions_path)
    candidate_sha = _git_output(["rev-parse", "--short", target_ref], repo_root=repo_root).strip() or target_ref

    req_changes = collect_req_diff_headings(resolved_base, target_ref, repo_root)
    doc_deltas = collect_governed_doc_deltas(resolved_base, target_ref, repo_root)
    rel_diff = collect_release_plan_diff(resolved_base, target_ref, repo_root)
    sampled = sample_accepted_tickets(resolved_base, target_ref, repo_root, sample_count=2, seed=seed)
    po_agenda_items = collect_po_agenda_items(week_label, query_jira=query_jira)
    card = method_scorecard.compute_scorecard(
        iso_week=week_label,
        repo_root=repo_root,
        ref=target_ref,
        po_sessions_path=po_sessions_path,
        query_jira=query_jira,
    )
    cont_po = card.get("continuous_po_reviews") or {}
    async_acc = int(cont_po.get("accepted_with_po_comment_count") or 0)
    async_weeks = {week_label} if async_acc >= 1 else None
    open_deviations = collect_open_review_deviations(
        po_sessions_path=po_sessions_path,
        reviews_dir=out_dir,
        async_active_weeks=async_weeks,
    )
    scorecard_md = method_scorecard.render_scorecard_markdown(card)

    lines = [
        f"# Weekly PO Decision Session Digest — {week_label}",
        "",
        f"* **Window**: `{start_date.isoformat()}` .. `{end_date.isoformat()}`",
        f"* **Last Approved Baseline**: `{resolved_base}`",
        f"* **Candidate Baseline**: `{target_ref} @ {candidate_sha}`",
        "* **Target PO Session Duration**: 30–60 minutes (`ATT-9545`)",
        "",
        "## 0. PO Agenda Items (`[PO-AGENDA]`)",
    ]
    if po_agenda_items:
        for item in po_agenda_items:
            lines.append(f"* **[{item['date']}]** {item['title']}")
    elif query_jira:
        lines.append("* None logged on the rolling `Wochen Review & Retro` ticket.")
    else:
        lines.append("* *(Run with `--with-jira` to auto-extract `[PO-AGENDA]` items from `Wochen Review & Retro`.)*")
    lines.extend([
        "",
        "## 1. New / Changed Requirements (`REQ-*` & `SYSREQ-*`)",
    ])
    if req_changes:
        for h in req_changes[:30]:
            lines.append(f"* `{h}`")
        if len(req_changes) > 30:
            lines.append(f"* *(+{len(req_changes) - 30} more — inspect `git diff {resolved_base}..{target_ref} -- docs/requirements/ docs/system/`)*")
    else:
        lines.append("* None in this baseline window.")

    lines.extend([
        "",
        "## 2. Governed Work-Product Working-Tip Deltas (`DOC-*`)",
    ])
    if doc_deltas:
        for d in doc_deltas:
            doc_id = d.get("document_id") or "DOC-?"
            ver = d.get("version") or "?"
            st = d.get("status") or "?"
            base_lbl = d.get("last_approved_baseline") or "Unbaselined"
            tip_lbl = d.get("working_tip_state") or ("Modified since window base" if d.get("changed_in_window") else "N/A")
            lines.append(
                f"* `{doc_id}` (`{d['path']}`, v`{ver}`, Status: `{st}`, "
                f"Baseline: `{base_lbl}`, Working-Tip-State: `{tip_lbl}`)"
            )
    else:
        lines.append("* None — all governed `DOC-*` work products are Clean relative to baseline.")

    lines.extend([
        "",
        "## 3. Release Scope Changes (`docs/management/release_plan.md`)",
        f"```text\n{rel_diff or 'No changes to release_plan.md.'}\n```",
        "",
        "## 4. Random Audit Sample (2 Accepted Tickets & Evidence)",
    ])
    if sampled:
        for t in sampled:
            ev = f"`{t['evidence_bundle']}`" if t["evidence_bundle"] else "*No per-ticket bundle yet*"
            doc = f"`{t['ticket_doc']}`" if t["ticket_doc"] else "*Legacy/Tier-C*"
            lines.append(f"* **{t['key']}** (`{t['commit_sha']}`): {t['summary']} — Evidence: {ev} | Doc: {doc}")
    else:
        lines.append("* No commits in window.")

    lines.extend([
        "",
        "## 5. Open Deviations",
    ])
    if open_deviations:
        for d in open_deviations:
            lines.append(f"* **{d['iso_week']}**: `{d.get('deviation', 'PO session not performed')}` — {d.get('notes', '')}")
    else:
        lines.append("* None.")

    lines.extend([
        "",
        "## 6. Weekly Method Scorecard",
        scorecard_md,
        "",
        "## 7. PO Decision Record Command (On-Demand / Release Milestone Batch Stamping)",
        f"```bash\n# On-demand PO session (without mandatory weekly doc re-stamping):\npython3 tools/po_weekly_session.py record-session --week {week_label} --baseline-sha {candidate_sha} --minutes <MINUTES> --approver \"<Human Name>\" --confirm-human-po --tag --post-jira --notes \"<Decisions>\"\n# Release milestone batch DOC-* stamping (e.g. V5.0.0-rc1 / V5.0.0):\npython3 tools/po_weekly_session.py record-session --week {week_label} --milestone <V-MILESTONE> --baseline-sha {candidate_sha} --minutes <MINUTES> --approver \"<Human Name>\" --confirm-human-po --stamp-all --notes \"<Milestone Decisions>\"\n```",
        "",
    ])

    os.makedirs(out_dir, exist_ok=True)
    out_path = os.path.join(out_dir, f"po_digest_{week_label}.md")
    with open(out_path, "w", encoding="utf-8") as f:
        f.write("\n".join(lines))
    return out_path, candidate_sha


def stamp_work_product_baseline_header(text, iso_week, baseline_sha, approver, milestone=None):
    """
    Stamps two-field PO baseline approval headers onto a governed DOC-* document:
      - **Status**: Approved
      - **Approver**: <human approver>
      - **Last-Approved-Baseline**: <YYYY-KWww|V-milestone @ short_sha>
      - **Working-Tip-State**: Clean
    """
    if milestone is not None and str(milestone).strip():
        ms_clean = str(milestone).strip()
        if not verify_requirement_governance.is_valid_milestone_label(ms_clean):
            raise ValueError(f"Invalid milestone '{milestone}' (expected V<major>.<minor>.<patch>[-<pre>]).")
        anchor_label = ms_clean
    else:
        anchor_label, _, _ = method_scorecard.parse_iso_week(iso_week)
    sha_clean = str(baseline_sha or "").strip()
    if not HEX_SHA_RE.match(sha_clean):
        raise ValueError(f"Invalid baseline_sha '{baseline_sha}' (expected 7-40 hex chars).")
    if not verify_requirement_governance._is_human_approver(approver):
        raise ValueError(f"Approver '{approver}' must be an authentic human approver.")
    short_sha = sha_clean[:8] if len(sha_clean) > 12 else sha_clean
    baseline_val = f"{anchor_label} @ {short_sha}"

    updated = verify_requirement_governance._upsert_header_field(text, "Status", "Approved")
    updated = verify_requirement_governance._upsert_header_field(updated, "Approver", approver.strip())
    updated = verify_requirement_governance._upsert_header_field(
        updated,
        "Last-Approved-Baseline",
        baseline_val,
        after_fields=("Approver", "Status"),
    )
    updated = verify_requirement_governance._upsert_header_field(
        updated,
        "Working-Tip-State",
        "Clean",
        after_fields=("Last-Approved-Baseline", "Approver", "Status"),
    )
    return updated


GENERIC_PLACEHOLDER_APPROVERS = frozenset({"human po", "po", "product owner", "human", "user"})
DISALLOWED_PO_APPROVAL_ROLES = frozenset({"agent1", "agent2", "qa"})


def _validate_human_po_authority(role, approver, require_explicit_confirm=False, confirm_human_po=False):
    """Enforce REQ-PRO-120 human-only PO approval guard against autonomous agents & generic placeholders (ATT-10278)."""
    norm_role = str(role or "").strip().lower()
    if norm_role in DISALLOWED_PO_APPROVAL_ROLES:
        raise ValueError(
            f"Role '{norm_role}' is strictly prohibited from recording or stamping Human PO baseline approvals (REQ-PRO-120 / ATT-10278)."
        )
    env_actor = str(os.environ.get("JIRA_ACTOR") or "").strip().lower()
    if env_actor in DISALLOWED_PO_APPROVAL_ROLES:
        raise ValueError(
            f"Autonomous subagent environment (JIRA_ACTOR='{env_actor}') is strictly prohibited from recording or stamping Human PO approvals (REQ-PRO-120 / ATT-10278)."
        )
    clean_approver = " ".join(str(approver or "").strip().split())
    if not clean_approver or clean_approver.lower() in GENERIC_PLACEHOLDER_APPROVERS or not verify_requirement_governance._is_human_approver(clean_approver):
        raise ValueError(
            f"Approver '{approver}' must be an authentic named human approver (generic placeholders like 'Human PO' or 'PO' are rejected; REQ-PRO-120 / ATT-10278)."
        )
    if require_explicit_confirm and not (confirm_human_po or os.environ.get("ATT_HUMAN_PO_SESSION") == "1"):
        raise ValueError(
            "CLI Human PO approval requires explicit --confirm-human-po (or ATT_HUMAN_PO_SESSION=1) to prevent unguarded autonomous agent execution (REQ-PRO-120 / ATT-10278)."
        )


def stamp_approved_baseline_in_docs(
    iso_week=None,
    baseline_sha=None,
    approver="Human PO",
    doc_paths=None,
    repo_root=REPO_ROOT,
    po_sessions_path=DEFAULT_PO_SESSIONS_PATH,
    require_session_record=True,
    require_trailer_commit=True,
    role="human",
    confirm_human_po=False,
    require_explicit_confirm=False,
    milestone=None,
):
    """
    Stamps Last-Approved-Baseline (milestone V* or ISO week YYYY-KWww) and resets Working-Tip-State: Clean
    across target governed documents, verifying an authentic Human-Approved record in po_sessions.jsonl first.
    """
    ms_clean = str(milestone or "").strip() or None
    if ms_clean is not None:
        if not verify_requirement_governance.is_valid_milestone_label(ms_clean):
            raise ValueError(f"Invalid milestone '{milestone}' (expected V<major>.<minor>.<patch>[-<pre>]).")
        anchor_label = ms_clean
        week_label = None
    else:
        if not iso_week:
            raise ValueError("Either iso_week or milestone is required for baseline stamping.")
        week_label, _, _ = method_scorecard.parse_iso_week(iso_week)
        anchor_label = week_label
    sha_clean = str(baseline_sha or "").strip()
    if not HEX_SHA_RE.match(sha_clean):
        raise ValueError(f"Invalid baseline_sha '{baseline_sha}' (expected 7-40 hex chars).")
    _validate_human_po_authority(
        role=role,
        approver=approver,
        require_explicit_confirm=require_explicit_confirm,
        confirm_human_po=confirm_human_po,
    )

    if require_session_record:
        sessions = verify_requirement_governance.load_authentic_po_sessions(
            repo_root=repo_root,
            po_sessions_path=po_sessions_path,
            require_trailer_commit=require_trailer_commit,
        )
        if not verify_requirement_governance.is_authentic_baseline_anchor(anchor_label, sha_clean, sessions):
            raise ValueError(
                f"Baseline '{anchor_label} @ {sha_clean}' is not anchored to an authentic "
                f"Human-Approved record in {po_sessions_path}."
            )

    targets = (
        list(doc_paths)
        if doc_paths is not None
        else verify_requirement_governance.discover_governed_work_products(repo_root=repo_root)
    )
    updated_paths = []
    for rel_path in targets:
        abs_path = rel_path if os.path.isabs(rel_path) else os.path.join(repo_root, rel_path)
        if not os.path.isfile(abs_path):
            continue
        with open(abs_path, "r", encoding="utf-8") as fh:
            orig = fh.read()
        stamped = stamp_work_product_baseline_header(orig, week_label, sha_clean, approver, milestone=ms_clean)
        if stamped != orig:
            with open(abs_path, "w", encoding="utf-8") as fh:
                fh.write(stamped)
            updated_paths.append(os.path.relpath(abs_path, repo_root).replace(os.sep, "/"))
    return updated_paths


def record_po_session(
    iso_week,
    performed=True,
    baseline_sha=None,
    minutes=None,
    approver="Human PO",
    notes="",
    po_sessions_path=DEFAULT_PO_SESSIONS_PATH,
    reviews_dir=DEFAULT_REVIEWS_DIR,
    repo_root=REPO_ROOT,
    tag_git=False,
    post_jira=False,
    role="coordinator",
    stamp_docs=None,
    stamp_all=False,
    confirm_human_po=False,
    require_explicit_confirm=False,
    milestone=None,
):
    """
    Record an authentic PO weekly/milestone decision session (Human-Approved) OR an explicit
    'PO session not performed' deviation. Never fabricates a synthetic approval.
    """
    week_label, _, _ = method_scorecard.parse_iso_week(iso_week)
    today = dt.date.today().isoformat()
    recorded_at = dt.datetime.now(dt.timezone.utc).isoformat()
    ms_clean = str(milestone or "").strip() or None
    if ms_clean is not None and not verify_requirement_governance.is_valid_milestone_label(ms_clean):
        raise ValueError(f"Invalid milestone '{milestone}' (expected V<major>.<minor>.<patch>[-<pre>]).")

    if performed:
        if not baseline_sha:
            raise ValueError("baseline_sha is required when recording an approved PO session.")
        sha_clean = str(baseline_sha).strip()
        if not HEX_SHA_RE.match(sha_clean):
            raise ValueError("baseline_sha must be a valid 7-40 character git commit SHA.")
        resolved_commit = _git_output(["rev-parse", "--verify", "--quiet", f"{sha_clean}^{{commit}}"], repo_root=repo_root).strip()
        if not resolved_commit or not verify_requirement_governance._sha_prefix_match(sha_clean, resolved_commit):
            raise ValueError(f"baseline_sha '{sha_clean}' does not resolve to a real git commit in {repo_root}.")
        _validate_human_po_authority(
            role=role,
            approver=approver,
            require_explicit_confirm=require_explicit_confirm,
            confirm_human_po=confirm_human_po,
        )
        try:
            mins_val = float(minutes) if minutes is not None else float("nan")
        except (TypeError, ValueError):
            mins_val = float("nan")
        if not math.isfinite(mins_val) or mins_val <= 0:
            raise ValueError("Positive finite measured --minutes is required when recording an approved PO session.")
        trailer = f"Human-Approved: {approver} {today} baseline={sha_clean}"
        record = {
            "schema_version": "1.0.0",
            "iso_week": week_label,
            "status": "APPROVED",
            "approver": approver,
            "baseline_sha": sha_clean,
            "minutes": round(mins_val, 1),
            "human_approved_trailer": trailer,
            "deviation": None,
            "notes": notes,
            "recorded_at": recorded_at,
        }
        if ms_clean is not None:
            record["milestone"] = ms_clean
        save_po_session_record(record, po_sessions_path)
        if stamp_all or stamp_docs:
            stamp_approved_baseline_in_docs(
                iso_week=week_label,
                baseline_sha=sha_clean,
                approver=approver,
                doc_paths=None if stamp_all else stamp_docs,
                repo_root=repo_root,
                po_sessions_path=po_sessions_path,
                require_session_record=True,
                require_trailer_commit=False,
                role=role,
                confirm_human_po=confirm_human_po,
                require_explicit_confirm=require_explicit_confirm,
                milestone=ms_clean,
            )
        if tag_git:
            tag_name = f"po-approved/{week_label}"
            msg = f"PO Weekly Baseline Approval {week_label}\n\n{trailer}\nMinutes: {record['minutes']}\nNotes: {notes}"
            subprocess.check_call(["git", "-C", repo_root, "tag", "-a", tag_name, baseline_sha, "-m", msg])
        if post_jira:
            import jira_util
            if hasattr(jira_util, "resolve_weekly_retro_ticket_for_post"):
                weekly_key = jira_util.resolve_weekly_retro_ticket_for_post(week_label, role=role)
            else:
                weekly_key = jira_util.ensure_weekly_retro_ticket(role=role, target_week=week_label)
            jira_util.add_comment(
                weekly_key,
                f"*Weekly PO Decision Session Approved ({week_label})*\n* `{trailer}`\n* Measured PO duration: `{record['minutes']} min`\n* Notes: {notes or 'Baseline approved.'}",
                role=role,
            )
        return record
    else:
        record = {
            "schema_version": "1.0.0",
            "iso_week": week_label,
            "status": "NOT_PERFORMED",
            "approver": None,
            "baseline_sha": baseline_sha,
            "minutes": None,
            "human_approved_trailer": None,
            "deviation": "PO session not performed",
            "notes": notes or "Weekly PO decision session did not take place; recorded truthfully with zero synthetic approval.",
            "recorded_at": recorded_at,
        }
        save_po_session_record(record, po_sessions_path)
        os.makedirs(reviews_dir, exist_ok=True)
        dev_path = os.path.join(reviews_dir, f"po_deviation_{week_label}.md")
        with open(dev_path, "w", encoding="utf-8") as f:
            f.write(
                f"# Open Deviation: PO session not performed ({week_label})\n\n"
                f"* **Status**: `NOT_PERFORMED` (Zero synthetic approval generated — `ATT-9545`)\n"
                f"* **Recorded At**: `{recorded_at}`\n"
                f"* **Notes**: {record['notes']}\n"
            )
        return record


def ensure_weekly_session_truthfulness(
    iso_week,
    po_sessions_path=DEFAULT_PO_SESSIONS_PATH,
    reviews_dir=DEFAULT_REVIEWS_DIR,
    async_accepted_count=0,
    async_ticket_keys=None,
):
    """
    Weekly truthfulness check aligned with method_scorecard precedence (ATT-10665 / REQ-PRO-190):
      APPROVED > ASYNC_ACTIVE > PLANNED_ABSENCE > NOT_PERFORMED.
    Never fabricates a synthetic PO approval.
    """
    week_label, _, _ = method_scorecard.parse_iso_week(iso_week)
    latest = resolve_latest_po_sessions_by_week(load_po_sessions(po_sessions_path)).get(week_label)
    latest_st = str((latest or {}).get("status") or "").strip().upper()
    if latest is not None and latest_st == "APPROVED":
        return latest

    if not isinstance(async_accepted_count, bool) and isinstance(async_accepted_count, int) and async_accepted_count >= 1:
        if latest is not None and latest_st == "ASYNC_ACTIVE" and int(latest.get("async_accepted_count") or 0) >= async_accepted_count:
            return latest
        return record_async_po_oversight(
            week_label,
            accepted_count=async_accepted_count,
            ticket_keys=async_ticket_keys,
            po_sessions_path=po_sessions_path,
        )
    if latest is not None and latest_st == "ASYNC_ACTIVE":
        return latest

    absence = get_po_absence_for_iso_week(week_label, po_sessions_path=po_sessions_path)
    if absence is not None or latest_st == "PLANNED_ABSENCE":
        if latest is not None and latest_st == "PLANNED_ABSENCE":
            return latest
        rec = {
            "schema_version": "1.0.0",
            "iso_week": week_label,
            "status": "PLANNED_ABSENCE",
            "start_date": absence["start_date"],
            "end_date": absence["end_date"],
            "note": absence.get("note", ""),
            "approver": None,
            "baseline_sha": None,
            "minutes": None,
            "human_approved_trailer": None,
            "deviation": None,
            "recorded_at": dt.datetime.now(dt.timezone.utc).isoformat(),
        }
        save_po_session_record(rec, po_sessions_path)
        return rec

    if latest is not None and latest_st == "NOT_PERFORMED":
        os.makedirs(reviews_dir, exist_ok=True)
        dev_path = os.path.join(reviews_dir, f"po_deviation_{week_label}.md")
        if not os.path.isfile(dev_path):
            with open(dev_path, "w", encoding="utf-8") as f:
                f.write(
                    f"# Open Deviation: PO session not performed ({week_label})\n\n"
                    f"* **Status**: `NOT_PERFORMED` (Zero synthetic approval generated — `ATT-9545`)\n"
                    f"* **Recorded At**: `{latest.get('recorded_at', '')}`\n"
                    f"* **Notes**: {latest.get('notes', '')}\n"
                )
        return latest
    return record_po_session(
        week_label,
        performed=False,
        po_sessions_path=po_sessions_path,
        reviews_dir=reviews_dir,
    )


def build_interactive_po_commit_message(
    ticket: str,
    summary: str,
    *,
    body: str = "",
    po_name: str = "Rainer Blind (PO)",
    agent_model: str = "human-only",
    verification: str = "",
    no_ticket_override: bool = False,
) -> str:
    """
    Build and validate a Rule 1.5 Interactive-PO commit message with mandatory
    `Interactive-PO:` and `Agent-Model:` trailers (ATT-10795 / C51-05).
    """
    summary_clean = " ".join(str(summary or "").strip().splitlines()).strip()
    if not summary_clean:
        raise ValueError("Commit summary must not be empty.")

    ticket_clean = str(ticket or "").strip().upper()
    if no_ticket_override:
        if not re.search(r"\[PO-OVERRIDE:\s*NO-TICKET\]", summary_clean, re.IGNORECASE):
            subject = f"[PO-OVERRIDE: NO-TICKET] {summary_clean}"
        else:
            subject = summary_clean
    else:
        if not re.match(r"^ATT-\d+$", ticket_clean):
            raise ValueError(f"Invalid Jira ticket key '{ticket}' (expected ATT-<N> or --no-ticket).")
        if summary_clean.upper().startswith(f"{ticket_clean}:"):
            subject = summary_clean
        else:
            subject = f"{ticket_clean}: {summary_clean}"

    po_clean = str(po_name or "").strip()
    model_clean = str(agent_model or "").strip()
    if not model_clean or verify_requirement_governance._is_unspecified_model_value(model_clean):
        raise ValueError(
            f"Invalid Agent-Model '{agent_model}' (expected 'human-only' or explicit model id)."
        )

    trailers = [
        f"Interactive-PO: {po_clean}",
        f"Agent-Model: {model_clean}",
    ]
    ver_clean = " ".join(str(verification or "").strip().splitlines()).strip()
    if ver_clean:
        trailers.append(f"Verification: {ver_clean}")

    parts = [subject]
    body_clean = str(body or "").strip()
    if body_clean:
        parts.append(body_clean)
    parts.append("\n".join(trailers))
    msg = "\n\n".join(parts)

    _, ipo_ok, ipo_err = verify_requirement_governance._has_valid_interactive_po_trailer(msg)
    if not ipo_ok:
        raise ValueError(ipo_err or f"Invalid Interactive-PO identity '{po_clean}'.")
    return msg


def run_interactive_po_commit(
    ticket: str,
    summary: str,
    *,
    body: str = "",
    po_name: str = "Rainer Blind (PO)",
    agent_model: str = "human-only",
    verification: str = "",
    no_ticket_override: bool = False,
    dry_run: bool = False,
    repo_root: str = REPO_ROOT,
):
    """Validate and optionally commit staged changes using the Rule 1.5 Interactive-PO lane."""
    msg = build_interactive_po_commit_message(
        ticket,
        summary,
        body=body,
        po_name=po_name,
        agent_model=agent_model,
        verification=verification,
        no_ticket_override=no_ticket_override,
    )
    if dry_run:
        return {"committed": False, "dry_run": True, "commit_sha": None, "message": msg}
    subprocess.check_call(["git", "-C", repo_root, "commit", "-m", msg])
    sha = subprocess.check_output(["git", "-C", repo_root, "rev-parse", "HEAD"], text=True).strip()
    return {"committed": True, "dry_run": False, "commit_sha": sha, "message": msg}


def main(argv=None):
    parser = argparse.ArgumentParser(description="Weekly PO Decision Session CLI (ATT-9545).")
    sub = parser.add_subparsers(dest="cmd", required=True)

    p_dig = sub.add_parser("generate-digest", help="Generate weekly PO digest markdown")
    p_dig.add_argument("--week", default=method_scorecard.current_iso_week())
    p_dig.add_argument("--ref", default="develop")
    p_dig.add_argument("--base-sha", default=None)
    p_dig.add_argument("--seed", type=int, default=None)
    p_dig.add_argument("--with-jira", action="store_true")

    p_rec = sub.add_parser("record-session", help="Record PO session approval or truthful NOT_PERFORMED deviation")
    p_rec.add_argument("--week", default=method_scorecard.current_iso_week())
    p_rec.add_argument("--milestone", default=None, help="Optional release milestone anchor (e.g. V5.0.0-rc1, V5.0.0) for milestone-scoped batch stamping")
    p_rec.add_argument("--baseline-sha", default=None)
    p_rec.add_argument("--minutes", type=float, default=None)
    p_rec.add_argument("--approver", default="")
    p_rec.add_argument("--notes", default="")
    p_rec.add_argument("--not-performed", action="store_true")
    p_rec.add_argument("--tag", action="store_true")
    p_rec.add_argument("--post-jira", action="store_true")
    p_rec.add_argument("--stamp-doc", action="append", default=None, help="Stamp Last-Approved-Baseline & Working-Tip-State: Clean onto specific governed doc(s)")
    p_rec.add_argument("--stamp-all", action="store_true", help="Stamp Last-Approved-Baseline & Working-Tip-State: Clean onto all governed docs")
    p_rec.add_argument("--confirm-human-po", action="store_true", help="Explicit confirmation that this approval was authorized live by the human PO (REQ-PRO-120)")
    p_rec.add_argument("--as", dest="role", default="coordinator")

    p_stamp = sub.add_parser("stamp-baseline", help="Stamp Last-Approved-Baseline (milestone V* or week) & Working-Tip-State: Clean against an existing Human-Approved session")
    p_stamp.add_argument("--week", default=None)
    p_stamp.add_argument("--milestone", default=None, help="Release milestone label (e.g. V5.0.0-rc1, V5.0.0)")
    p_stamp.add_argument("--baseline-sha", required=True)
    p_stamp.add_argument("--approver", default="")
    p_stamp.add_argument("--doc", action="append", default=None, help="Specific governed doc path(s) to stamp")
    p_stamp.add_argument("--all", action="store_true", help="Stamp all governed DOC-* work products")
    p_stamp.add_argument("--confirm-human-po", action="store_true", help="Explicit confirmation that this baseline stamp was authorized live by the human PO (REQ-PRO-120)")
    p_stamp.add_argument("--as", dest="role", default="human")

    p_dev = sub.add_parser("check-deviations", help="Surface NOT_PERFORMED / missing weekly PO review sessions as open deviations")
    p_dev.add_argument("--json", action="store_true", help="Print JSON output")
    p_dev.add_argument("--strict", action="store_true", help="Exit 1 if any open deviation exists")

    p_truth = sub.add_parser("ensure-truthfulness", help="Record truthful ASYNC_ACTIVE, PLANNED_ABSENCE, or NOT_PERFORMED status if target week lacks an APPROVED session")
    p_truth.add_argument("--week", default=method_scorecard.current_iso_week())
    p_truth.add_argument("--async-accepted-count", type=int, default=0, help="Count of in-window async PO acceptances (Erledigt + PO comment)")
    p_truth.add_argument("--async-ticket-key", action="append", default=None, help="Optional Jira key(s) of async PO-accepted tickets")

    p_poc = sub.add_parser("po-commit", help="Commit staged changes with validated Rule 1.5 Interactive-PO & Agent-Model trailers (ATT-10795)")
    p_poc.add_argument("--ticket", default="", help="Jira ticket key (ATT-<N>) unless --no-ticket is set")
    p_poc.add_argument("-m", "--message", required=True, help="Commit subject summary")
    p_poc.add_argument("--body", default="", help="Optional commit body paragraph")
    p_poc.add_argument("--po-name", default="Rainer Blind (PO)", help="Human PO name for Interactive-PO trailer")
    p_poc.add_argument("--model", default="human-only", help="Agent-Model trailer (default: human-only)")
    p_poc.add_argument("--verification", default="", help="Optional Verification: command & result trailer")
    p_poc.add_argument("--no-ticket", action="store_true", help="Rule 1.4 urgent override ([PO-OVERRIDE: NO-TICKET])")
    p_poc.add_argument("--dry-run", action="store_true", help="Validate and print formatted commit message without committing")
    p_poc.add_argument("--repo-root", default=REPO_ROOT, help="Git repository root")
    p_poc.add_argument("--json", action="store_true", help="Print JSON output")

    args = parser.parse_args(argv)
    try:
        if args.cmd == "generate-digest":
            path, sha = generate_weekly_digest(
                iso_week=args.week, target_ref=args.ref, base_sha=args.base_sha,
                query_jira=args.with_jira, seed=args.seed,
            )
            print(f"Generated weekly PO digest: {path} (candidate baseline: {sha})")
        elif args.cmd == "record-session":
            rec = record_po_session(
                iso_week=args.week,
                performed=not args.not_performed,
                baseline_sha=args.baseline_sha,
                minutes=args.minutes,
                approver=args.approver,
                notes=args.notes,
                tag_git=args.tag,
                post_jira=args.post_jira,
                role=args.role,
                stamp_docs=args.stamp_doc,
                stamp_all=args.stamp_all,
                confirm_human_po=args.confirm_human_po,
                require_explicit_confirm=(not args.not_performed),
                milestone=args.milestone,
            )
            print(json.dumps(rec, indent=2, sort_keys=True))
        elif args.cmd == "stamp-baseline":
            if not args.all and not args.doc:
                parser.error("stamp-baseline requires --all or at least one --doc")
            if not args.week and not args.milestone:
                parser.error("stamp-baseline requires --milestone or --week")
            updated = stamp_approved_baseline_in_docs(
                iso_week=args.week,
                baseline_sha=args.baseline_sha,
                approver=args.approver,
                doc_paths=None if args.all else args.doc,
                role=args.role,
                confirm_human_po=args.confirm_human_po,
                require_explicit_confirm=True,
                milestone=args.milestone,
            )
            print(json.dumps({"stamped_docs": updated}, indent=2))
        elif args.cmd == "check-deviations":
            devs = collect_open_review_deviations()
            if args.json:
                print(json.dumps({"open_deviations": devs, "count": len(devs)}, indent=2, sort_keys=True))
            elif devs:
                print(f"OPEN DEVIATIONS ({len(devs)}):")
                for d in devs:
                    print(f"  - {d['iso_week']}: [{d['status']}] {d['deviation']} — {d['notes']}")
            else:
                print("PASS: Zero open weekly PO review deviations.")
            return 1 if (args.strict and devs) else 0
        elif args.cmd == "ensure-truthfulness":
            rec = ensure_weekly_session_truthfulness(
                args.week,
                async_accepted_count=args.async_accepted_count,
                async_ticket_keys=args.async_ticket_key,
            )
            print(json.dumps(rec, indent=2, sort_keys=True))
        elif args.cmd == "po-commit":
            res = run_interactive_po_commit(
                args.ticket,
                args.message,
                body=args.body,
                po_name=args.po_name,
                agent_model=args.model,
                verification=args.verification,
                no_ticket_override=args.no_ticket,
                dry_run=args.dry_run,
                repo_root=args.repo_root,
            )
            if args.json:
                print(json.dumps(res, indent=2, sort_keys=True))
            else:
                print(res["message"])
    except ValueError as err:
        print(f"Error: {err}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
