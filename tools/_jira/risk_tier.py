"""Modularized Jira subsystem `risk_tier` behind `tools/jira_util.py`."""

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

def _resolve_tier_changes_log_path(audit_log_path=None, repo_root=None):
    if audit_log_path:
        return audit_log_path
    base = repo_root or os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
    return os.path.join(base, ju.TIER_CHANGES_REL_PATH)


def append_tier_change_audit_record(
    issue_key,
    previous_tier,
    new_tier,
    action,
    role="coordinator",
    po_override=False,
    reason=None,
    issue_summary="",
    repo_root=None,
    audit_log_path=None,
):
    """Append a structured JSONL audit record for a set-tier transition (ATT-9896 AC 3)."""
    log_path = _resolve_tier_changes_log_path(audit_log_path=audit_log_path, repo_root=repo_root)
    parent = os.path.dirname(log_path)
    if parent:
        os.makedirs(parent, exist_ok=True)
    record = {
        "timestamp_utc": ju.datetime.now(timezone.utc).isoformat(),
        "issue_key": issue_key,
        "previous_tier": previous_tier,
        "new_tier": new_tier,
        "action": action,
        "actor_role": role,
        "po_override": bool(po_override),
        "reason": reason,
        "issue_summary": issue_summary or "",
    }
    with open(log_path, "a", encoding="utf-8") as f:
        f.write(json.dumps(record, sort_keys=True) + "\n")
    return log_path


def read_tier_change_audit_log(issue_key=None, repo_root=None, audit_log_path=None):
    """Read persisted set-tier change audit records, optionally filtered by issue_key."""
    log_path = _resolve_tier_changes_log_path(audit_log_path=audit_log_path, repo_root=repo_root)
    if not os.path.isfile(log_path):
        return []
    records = []
    with open(log_path, "r", encoding="utf-8") as f:
        for line in f:
            raw = line.strip()
            if not raw:
                continue
            rec = json.loads(raw)
            if issue_key is None or rec.get("issue_key") == issue_key:
                records.append(rec)
    return records


def _parse_risk_tier_token(raw_val):
    """
    Bidirectional case-insensitive parser mapping canonical tiers ('tier-a', 'a'),
    Jira Cloud customfield_10206 option values ('Tier A (High Risk)', 'Tier B (Standard)',
    'Tier C (Low Risk)'), and option IDs ('10020', '10021', '10022') to 'tier-a'|'tier-b'|'tier-c'.
    Returns None when unrecognized.
    """
    if raw_val is None:
        return None
    if isinstance(raw_val, dict):
        opt_id = str(raw_val.get("id") or "").strip()
        if opt_id in ju.RISK_TIER_OPTION_IDS:
            return ju.RISK_TIER_OPTION_IDS[opt_id]
        raw_val = raw_val.get("value") or raw_val.get("name") or ""
    text = str(raw_val).strip()
    if not text:
        return None
    if text in ju.RISK_TIER_OPTION_IDS:
        return ju.RISK_TIER_OPTION_IDS[text]
    low = text.lower()
    for canon, opt_label in ju.RISK_TIER_FIELD_OPTIONS.items():
        if low == opt_label.lower():
            return canon
    norm = low.replace("_", "-").replace(" ", "-")
    aliases = {
        "a": "tier-a", "tier-a": "tier-a", "tiera": "tier-a",
        "b": "tier-b", "tier-b": "tier-b", "tierb": "tier-b",
        "c": "tier-c", "tier-c": "tier-c", "tierc": "tier-c",
    }
    if norm in aliases:
        return aliases[norm]
    m = re.match(r"^tier[\s_-]*([abc])(?:\b|[\s_-]*\(.*\)$)", low)
    if m:
        return f"tier-{m.group(1)}"
    return None


def normalize_risk_tier(tier):
    """Normalize 'a'|'tier-a'|'Tier A'|'Tier A (High Risk)' etc. to canonical 'tier-a'|'tier-b'|'tier-c'; exit(1) if invalid."""
    norm = _parse_risk_tier_token(tier)
    if not norm:
        print(
            f"Error: Invalid risk tier '{tier}'. Allowed tiers: {', '.join(ju.VALID_RISK_TIERS)} (ATT-9540).",
            file=sys.stderr,
        )
        sys.exit(1)
    return norm


def format_risk_tier_field_value(tier):
    """Format canonical risk tier into Jira Cloud customfield_10206 select option payload."""
    norm = normalize_risk_tier(tier)
    return {"value": ju.RISK_TIER_FIELD_OPTIONS[norm]}


def extract_risk_tier_from_field(raw_val):
    """Extract canonical 'tier-a'|'tier-b'|'tier-c' from Jira customfield_10206 value (dict, string, or None)."""
    return _parse_risk_tier_token(raw_val)


def extract_risk_tier_from_labels(labels):
    """Extract highest-risk canonical 'tier-a'|'tier-b'|'tier-c' from a labels iterable, or None."""
    norm_labels = [str(l).strip().lower() for l in (labels or [])]
    found = [t for t in ju.VALID_RISK_TIERS if t in norm_labels]
    if not found:
        return None
    return max(found, key=lambda t: ju.RISK_TIER_RANK[t])


def extract_risk_tier_with_source(issue_or_fields):
    """
    Extract canonical risk tier from customfield_10206 first, falling back to legacy tier-* labels.
    Returns (tier_or_None, source_or_None) where source is 'customfield_10206' or 'labels'.
    """
    fields = issue_or_fields.get("fields", issue_or_fields) if isinstance(issue_or_fields, dict) else {}
    if not isinstance(fields, dict):
        return None, None
    field_tier = extract_risk_tier_from_field(fields.get(ju.RISK_TIER_FIELD_ID))
    if field_tier:
        return field_tier, ju.RISK_TIER_FIELD_ID
    label_tier = extract_risk_tier_from_labels(fields.get("labels"))
    if label_tier:
        return label_tier, "labels"
    return None, None


def extract_risk_tier(issue_or_fields):
    """Extract canonical 'tier-a'|'tier-b'|'tier-c' from customfield_10206 first, falling back to labels."""
    tier, _ = extract_risk_tier_with_source(issue_or_fields)
    return tier


def get_issue_risk_tier(issue_or_fields):
    """Extract canonical risk tier from a Jira issue or fields dict (customfield_10206 with label fallback)."""
    return extract_risk_tier(issue_or_fields)


def set_risk_tier(
    issue_key,
    target_tier,
    po_override=False,
    reason=None,
    role="coordinator",
    repo_root=None,
    audit_log_path=None,
):
    """
    Assign or escalate a ticket's risk tier in Jira Cloud customfield_10206 AND labels
    (tier-a / tier-b / tier-c) per ATT-9540 / ATT-9963, and append an audit record to
    docs/engineering/metrics/tier_changes.jsonl (ATT-9896 AC 3).
    Upward escalation is permitted and logged in Jira; silent downgrade is prohibited unless --po-override.
    """
    config = ju.get_config(role=role)
    norm_target = normalize_risk_tier(target_tier)
    url = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}?fields=labels,summary,{ju.RISK_TIER_FIELD_ID}"
    issue = ju.jira_request(url, role=role)
    fields = issue.get("fields") or {}
    existing_labels = list(fields.get("labels") or [])
    current_tier = extract_risk_tier(fields)

    if current_tier and ju.RISK_TIER_RANK[norm_target] < ju.RISK_TIER_RANK[current_tier] and not po_override:
        print(
            f"Error: Silent risk-tier downgrade on {issue_key} from '{current_tier}' to '{norm_target}' is prohibited (ATT-9540).\n"
            f"Pass --po-override only after explicit PO authorization.",
            file=sys.stderr,
        )
        sys.exit(1)

    new_labels = [l for l in existing_labels if str(l).strip().lower() not in ju.VALID_RISK_TIERS]
    new_labels.append(norm_target)
    put_fields = {"labels": new_labels}
    if not ju.is_datacenter(config):
        put_fields[ju.RISK_TIER_FIELD_ID] = format_risk_tier_field_value(norm_target)
    put_url = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}"
    ju.jira_request(put_url, method="PUT", payload={"fields": put_fields}, role=role)

    if current_tier != norm_target:
        if current_tier is None:
            action = "assign"
        elif ju.RISK_TIER_RANK[norm_target] > ju.RISK_TIER_RANK[current_tier]:
            action = "escalate"
        else:
            action = "downgrade_po_override"
        append_tier_change_audit_record(
            issue_key=issue_key,
            previous_tier=current_tier,
            new_tier=norm_target,
            action=action,
            role=role,
            po_override=po_override,
            reason=reason,
            issue_summary=fields.get("summary") or "",
            repo_root=repo_root,
            audit_log_path=audit_log_path,
        )

    if current_tier and current_tier != norm_target:
        direction = "escalated" if ju.RISK_TIER_RANK[norm_target] > ju.RISK_TIER_RANK[current_tier] else "downgraded (PO override)"
        reason_suffix = f" Rationale: {reason}" if reason else ""
        ju.add_comment(
            issue_key,
            f"Risk tier {direction}: `{current_tier}` -> `{norm_target}` (ATT-9540).{reason_suffix}",
            role=role,
        )
        print(f"Risk tier for {issue_key} {direction}: {current_tier} -> {norm_target}.")
    else:
        print(f"Set risk tier for {issue_key} to {norm_target}.")
    return norm_target


def backfill_risk_tier_field(
    dry_run=False,
    role="coordinator",
    sprint_ids=None,
    include_active_sprint=True,
    config=None,
):
    """
    Sync customfield_10206 on open non-subtask tickets in 447/453/454 and the active sprint
    that have a legacy tier-* label but empty customfield_10206 (ATT-9963).
    Idempotent: skips issues where customfield_10206 is already populated.
    """
    if not dry_run:
        ju._reject_qa_role_for_non_audit(role, "backfilling customfield_10206")
    if config is None:
        config = ju.get_config(role=role)
    if ju.is_datacenter(config):
        print("Skipping backfill-tier-field: customfield_10206 is a Jira Cloud field.", file=sys.stderr)
        return {"scanned": 0, "updated": [], "already_populated": 0, "unclassified": [], "dry_run": dry_run}

    base = (config.get("JIRA_URL") or "").rstrip("/")
    target_sprints = []
    default_ids = (
        [ju.PO_RELEASED_QUEUE_SPRINT_ID, ju.PO_REVIEW_QUEUE_SPRINT_ID, ju.PO_SYSTEMTEST_QUEUE_SPRINT_ID]
        if sprint_ids is None
        else list(sprint_ids)
    )
    for sid in default_ids:
        if sid is not None and int(sid) not in target_sprints:
            target_sprints.append(int(sid))

    if include_active_sprint and sprint_ids is None:
        try:
            boards = (ju.jira_request(f"{base}/rest/agile/1.0/board", role=role) or {}).get("values") or []
            if boards:
                active_sprint = ju.resolve_active_sprint(boards[0]["id"], role=role)
                if active_sprint and active_sprint.get("id") is not None:
                    active_id = int(active_sprint["id"])
                    if active_id not in target_sprints:
                        target_sprints.append(active_id)
        except Exception as exc:
            print(f"Warning: Could not resolve active sprint for backfill ({exc}).", file=sys.stderr)

    if not target_sprints:
        print("No target sprints resolved for backfill-tier-field.")
        return {"scanned": 0, "updated": [], "already_populated": 0, "unclassified": [], "dry_run": dry_run}

    sprint_csv = ", ".join(str(s) for s in target_sprints)
    jql = (
        f"project = ATT AND issuetype not in subTaskIssueTypes() "
        f"AND status != 'Erledigt' AND sprint in ({sprint_csv}) ORDER BY rank ASC"
    )
    issues = ju.paged_jql_search(
        jql,
        ["summary", "status", "issuetype", "labels", ju.RISK_TIER_FIELD_ID],
        role=role,
        config=config,
    )

    updated = []
    already_populated = 0
    unclassified = []
    for issue in issues:
        key = issue.get("key")
        fields = issue.get("fields") or {}
        itype = fields.get("issuetype") or {}
        itype_name = str(itype.get("name") or "").strip().lower()
        if itype.get("subtask") or itype_name in ("sub-task", "subtask", "unteraufgabe", "epic"):
            continue
        field_tier = extract_risk_tier_from_field(fields.get(ju.RISK_TIER_FIELD_ID))
        if field_tier:
            already_populated += 1
            continue
        label_tier = extract_risk_tier_from_labels(fields.get("labels"))
        if not label_tier:
            if key:
                unclassified.append(key)
            continue
        field_payload = format_risk_tier_field_value(label_tier)
        if dry_run:
            print(f"[DRY-RUN] Would backfill {key} {ju.RISK_TIER_FIELD_ID}={field_payload['value']} (from labels: {label_tier})")
        else:
            ju.jira_request(
                f"{base}/rest/api/2/issue/{key}",
                method="PUT",
                payload={"fields": {ju.RISK_TIER_FIELD_ID: field_payload}},
                role=role,
            )
            print(f"Backfilled {key}: {ju.RISK_TIER_FIELD_ID}={field_payload['value']} (from labels: {label_tier})")
        updated.append({"key": key, "tier": label_tier, "value": field_payload["value"]})

    mode = "DRY-RUN" if dry_run else "APPLIED"
    print(
        f"backfill-tier-field ({mode}): scanned={len(issues)}, updated={len(updated)}, "
        f"already_populated={already_populated}, unclassified={len(unclassified)}"
    )
    return {
        "scanned": len(issues),
        "updated": updated,
        "already_populated": already_populated,
        "unclassified": unclassified,
        "dry_run": dry_run,
    }


def validate_story_points(points):
    """
    Validates that `points` is a canonical Fibonacci Story Point value from
    ALLOWED_FIBONACCI_STORY_POINTS = (0, 1, 2, 3, 5, 8, 13, 21), or None when cleared.
    Returns (float_value_or_None, display_string). Exits with code 1 on invalid input.
    """
    if points is None or str(points).lower().strip() in ("none", "clear", "null", ""):
        return None, "None"
    allowed_str = ", ".join(str(x) for x in ju.ALLOWED_FIBONACCI_STORY_POINTS)
    try:
        pts_float = float(points)
    except (ValueError, TypeError):
        print(
            f"Error: Invalid story points '{points}'. Must be a Fibonacci number ({allowed_str}) or 'none'.",
            file=sys.stderr,
        )
        sys.exit(1)
    if pts_float < 0:
        print(f"Error: Story points cannot be negative ({pts_float}).", file=sys.stderr)
        sys.exit(1)
    if not pts_float.is_integer() or int(pts_float) not in ju.ALLOWED_FIBONACCI_STORY_POINTS:
        disp = int(pts_float) if pts_float.is_integer() else pts_float
        print(
            f"Error: Story points '{disp}' is not an allowed Fibonacci number. "
            f"Allowed Fibonacci values: {allowed_str} (or 'none').",
            file=sys.stderr,
        )
        sys.exit(1)
    pts_int = int(pts_float)
    return float(pts_int), f"{pts_int} SP"
