"""Modularized Jira subsystem `issues_and_releases` behind `tools/jira_util.py`."""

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
DEFAULT_ACCEPTANCE_REVERT_WINDOW_DAYS = ju.DEFAULT_ACCEPTANCE_REVERT_WINDOW_DAYS

def add_comment(issue_key, text, role="agent1"):
    try:
        text = ju.resolve_text_input(text)
    except ValueError as err:
        print(f"Error: {err}", file=sys.stderr)
        sys.exit(1)

    is_clean, clean_errors = ju.validate_clean_review_text(text, context="Comment")
    if not is_clean:
        print(f"Error: Comment rejected for {issue_key} (ATT-9519):", file=sys.stderr)
        for err in clean_errors:
            print(f"  - {err}", file=sys.stderr)
        sys.exit(1)

    config = ju.get_config(role=role)
    url = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}/comment"

    identity_prefix = ju.get_comment_prefix(role)
    full_text = identity_prefix + text

    payload = {
        "body": full_text
    }
    ju.jira_request(url, method="POST", payload=payload, role=role)
    print(f"Comment added to {issue_key}.")


def update_comment(issue_key, comment_id, text, role="agent1"):
    """Update an existing Jira comment in place via REST API v2 (accepts string/wiki markup bodies)."""
    try:
        text = ju.resolve_text_input(text)
    except ValueError as err:
        print(f"Error: {err}", file=sys.stderr)
        sys.exit(1)

    is_clean, clean_errors = ju.validate_clean_review_text(text, context="Comment")
    if not is_clean:
        print(f"Error: Comment update rejected for {issue_key} (ATT-9519):", file=sys.stderr)
        for err in clean_errors:
            print(f"  - {err}", file=sys.stderr)
        sys.exit(1)

    config = ju.get_config(role=role)
    url = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}/comment/{comment_id}"

    identity_prefix = ju.get_comment_prefix(role)
    full_text = text if (identity_prefix and text.startswith(identity_prefix)) else (identity_prefix + text)

    payload = {
        "body": full_text
    }
    ju.jira_request(url, method="PUT", payload=payload, role=role)
    print(f"Comment {comment_id} updated on {issue_key}.")

def search_issues(jql, role="agent1"):
    config = ju.get_config(role=role)
    url = ju.get_search_endpoint(config)
    payload = {
        "jql": jql,
        "fields": ["summary", "status", "issuetype"]
    }
    data = ju.jira_request(url, method="POST", payload=payload, role=role)
    for i in data.get("issues", []):
        itype = i['fields']['issuetype']['name']
        print(f"{i['key']}: [{itype}] {i['fields']['summary']} [{i['fields']['status']['name']}]")

def paged_jql_search(jql, fields, role="agent1", config=None, max_total=5000):
    """
    Executes a paginated JQL search supporting both Jira Cloud (nextPageToken)
    and Jira Data Center (startAt). Returns a list of issue dictionaries.
    """
    if config is None:
        config = ju.get_config(role=role)
    url = ju.get_search_endpoint(config)
    is_dc = ju.is_datacenter(config)
    results = []
    start_at = 0
    next_token = None
    page_size = 100

    while True:
        payload = {
            "jql": jql,
            "fields": fields,
            "maxResults": page_size
        }
        if is_dc:
            payload["startAt"] = start_at
        elif next_token:
            payload["nextPageToken"] = next_token

        data = ju.jira_request(url, method="POST", payload=payload, role=role)
        issues = data.get("issues", [])
        if not issues:
            break
        results.extend(issues)
        if len(results) >= max_total:
            break

        if is_dc:
            start_at += len(issues)
            total = data.get("total", 0)
            if start_at >= total or len(issues) < page_size:
                break
        else:
            if data.get("isLast", True):
                break
            next_token = data.get("nextPageToken")
            if not next_token:
                break

    return results

def list_epics(role="agent1", config=None):
    """
    REQ-PRO-040.1 / TST-PRO-040.1:
    Lists all Epics in the project with Done/Open child ticket counts.
    Supports both Jira Cloud and Jira Data Center deployments.
    """
    if config is None:
        config = ju.get_config(role=role)

    jql = "issuetype = Epic ORDER BY key ASC"
    fields = ["summary", "status", "issuetype"]
    epics = ju.paged_jql_search(jql, fields, role=role, config=config)

    if not epics:
        print("No Epics found in project.")
        return

    epic_keys = [e["key"] for e in epics]
    done_counts = {k: 0 for k in epic_keys}
    open_counts = {k: 0 for k in epic_keys}

    is_dc = ju.is_datacenter(config)
    epic_field = ju.get_epic_link_field(config) if is_dc else None
    fields_to_fetch = ["status", "parent"]
    if epic_field:
        fields_to_fetch.append(epic_field)

    chunk_size = 50
    for idx in range(0, len(epic_keys), chunk_size):
        chunk = epic_keys[idx:idx + chunk_size]
        keys_str = ",".join(chunk)
        if is_dc:
            child_jql = f'"{epic_field}" in ({keys_str}) OR parent in ({keys_str})'
        else:
            child_jql = f'parent in ({keys_str})'

        children = ju.paged_jql_search(child_jql, fields_to_fetch, role=role, config=config)
        for ch in children:
            f = ch.get("fields", {})
            pk = f.get("parent", {}).get("key")
            if not pk and epic_field:
                pval = f.get(epic_field)
                pk = pval.get("key") if isinstance(pval, dict) else pval

            if pk in done_counts:
                st_name = f.get("status", {}).get("name", "").lower().strip()
                if st_name in ("erledigt", "done", "closed", "geschlossen", "resolved"):
                    done_counts[pk] += 1
                else:
                    open_counts[pk] += 1

    total_epics = len(epics)
    closed_epics = 0
    open_epics = 0

    header_line = f"{'Key':<10} {'Status':<16} {'Done':>5} {'Open':>5}   {'Summary'}"
    sep = "-" * max(len(header_line), 95)
    print("=" * len(sep))
    print("Project Epics & Completion Overview (Canonical Epic Taxonomy)")
    print("=" * len(sep))
    print(header_line)
    print(sep)

    for e in epics:
        k = e["key"]
        st = e.get("fields", {}).get("status", {}).get("name", "")
        sm = e.get("fields", {}).get("summary", "")
        st_lower = st.lower().strip()
        if st_lower in ("erledigt", "done", "closed", "geschlossen", "resolved"):
            closed_epics += 1
        else:
            open_epics += 1
        print(f"{k:<10} {st:<16} {done_counts[k]:>5} {open_counts[k]:>5}   {sm}")

    print(sep)
    print(f"Total Epics: {total_epics} ({closed_epics} Erledigt, {open_epics} Open)")
    print("=" * len(sep))

def close_epic(epic_key, role="coordinator", config=None):
    """
    REQ-PRO-040.2 / TST-PRO-040.2:
    Closes an Epic to 'Erledigt' under triple guardrail enforcement:
    1. Role Guard: Restricted strictly to 'coordinator' (rejects 'agent1', 'agent2').
    2. Issue Type Guard: Verifies target issue is an 'Epic' (rejects standard parent tickets).
    3. Completeness Guard: Verifies 0 open child tickets (aborts with list of unfinished tickets).
    """
    if config is None:
        config = ju.get_config(role=role)

    # Guard 1: Role check
    if role != "coordinator":
        print(f"ERROR: Role '{role}' is not authorized to close Epics.\n"
              f"Closing an Epic is restricted strictly to '--as coordinator'.",
              file=sys.stderr)
        sys.exit(1)

    # Fetch issue details
    url = f"{config['JIRA_URL']}/rest/api/2/issue/{epic_key}?fields=issuetype,status,summary"
    issue_info = ju.jira_request(url, role=role)
    fields = issue_info.get("fields", {})
    itype_name = fields.get("issuetype", {}).get("name", "")
    summary = fields.get("summary", "")

    # Guard 2: Issue Type check
    if itype_name.lower() != "epic":
        print(f"ERROR: '{epic_key}' is not an Epic (issue type is '{itype_name}').\n"
              f"Standard parent tickets (Feature, Bug, Verbesserung) cannot be closed by agents (REQ-PRO-016 Human Decision Gate).",
              file=sys.stderr)
        sys.exit(1)

    # Guard 3: Completeness check
    is_dc = ju.is_datacenter(config)
    if is_dc:
        epic_field = ju.get_epic_link_field(config)
        child_jql = f'"{epic_field}" = "{epic_key}" OR parent = "{epic_key}"'
        fields_to_fetch = ["summary", "status", "issuetype", epic_field, "parent"]
    else:
        child_jql = f'parent = "{epic_key}"'
        fields_to_fetch = ["summary", "status", "issuetype", "parent"]

    child_issues = ju.paged_jql_search(child_jql, fields_to_fetch, role=role, config=config)

    open_children = []
    for c in child_issues:
        st_name = c.get("fields", {}).get("status", {}).get("name", "")
        st_lower = st_name.lower().strip()
        is_done = st_lower in ("erledigt", "done", "closed", "geschlossen", "resolved")
        if not is_done:
            open_children.append((c.get("key"), st_name, c.get("fields", {}).get("summary", "")))

    if open_children:
        print(f"ERROR: Cannot close Epic '{epic_key}': {len(open_children)} open child ticket(s) remain:\n", file=sys.stderr)
        for k, st, sm in open_children:
            print(f"  - {k}: [{st}] {sm}", file=sys.stderr)
        print(f"\nAll child tickets must be in 'Erledigt' before an Epic can be closed.", file=sys.stderr)
        sys.exit(1)

    # All guardrails passed -> transition Epic to Erledigt
    ju.transition_issue(epic_key, "erledigt", role=role, allow_epic_close=True)
    print(f"Epic '{epic_key}' ({summary}) successfully verified and closed.")

def update_issue_description(issue_key, description, role="agent1"):
    if description.startswith("@") and os.path.exists(description[1:]):
        with open(description[1:], "r", encoding="utf-8") as f:
            description = f.read()

    config = ju.get_config(role=role)
    url = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}"
    payload = {
        "fields": {
            "description": description
        }
    }
    ju.jira_request(url, method="PUT", payload=payload, role=role)
    print(f"Description updated for {issue_key}.")

def update_issue_summary(issue_key, summary, role="agent1"):
    config = ju.get_config(role=role)
    url = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}"
    payload = {
        "fields": {
            "summary": summary
        }
    }
    ju.jira_request(url, method="PUT", payload=payload, role=role)
    print(f"Summary updated for {issue_key}.")

def set_parent(issue_key, parent_key, role="agent1"):
    config = ju.get_config(role=role)
    url = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}"
    if ju.is_datacenter(config):
        payload = {
            "fields": {
                ju.get_epic_link_field(config): parent_key
            }
        }
    else:
        payload = {
            "fields": {
                "parent": {"key": parent_key}
            }
        }
    ju.jira_request(url, method="PUT", payload=payload, role=role)
    print(f"Parent of {issue_key} updated to {parent_key}.")

def create_subtask(parent_key, summary, description, role="coordinator", add_to_sprint=False, fix_version=None):
    if fix_version:
        print("Error: Sub-tasks must not get a solution ('Lösungsversion') assigned! (Governance mandate)", file=sys.stderr)
        sys.exit(1)

    # Normalize summary prefixes to ensure identical standardized prefix across all tickets
    # Mandate: "The first part of the name of the sub-tasks must be identical over all main tickets."
    for subtag in ["[subtask]", "[sub-task]", "[sub task]"]:
        if summary.lower().startswith(subtag):
            summary = summary[len(subtag):].strip()

    stage_prefixes = [
        (r'^\[analysis(?:\s*-\s*bounce\s*(\d+))?\]', '[Analysis]'),
        (r'^\[(req\s*&\s*test\s*spec|test-spec|test\s*spec|specification|spec)(?:\s*-\s*bounce\s*(\d+))?\]', '[Req & Test Spec]'),
        (r'^\[(impl-plan|impl\s*plan|design|plan)(?:\s*-\s*bounce\s*(\d+))?\]', '[Impl-Plan]'),
        (r'^\[(implementation|impl)(?:\s*-\s*bounce\s*(\d+))?\]', '[Implementation]'),
        (r'^\[(test|verification)(?:\s*-\s*bounce\s*(\d+))?\]', '[Test]'),
    ]
    detected_prefix = None
    for pattern, prefix in stage_prefixes:
        m_pref = re.search(pattern, summary, re.IGNORECASE)
        if m_pref:
            bounce_grp = m_pref.group(m_pref.re.groups) if m_pref.re.groups else None
            if bounce_grp:
                detected_prefix = f"{prefix.rstrip(']')} - Bounce {bounce_grp}]"
            else:
                detected_prefix = prefix
            break

    config = ju.get_config(role=role)

    # Mandate: Sub-tasks must have the name of the main ticket in the summary.
    try:
        parent_data = ju.jira_request(f"{config['JIRA_URL']}/rest/api/2/issue/{parent_key}?fields=summary", role=role)
        parent_summary = parent_data.get("fields", {}).get("summary", "")
        if parent_summary:
            clean_parent = parent_summary
            for tag in ["[Feature]", "[Bug]", "[Verbesserung]", "[Subtask]", "[Task]"]:
                clean_parent = clean_parent.replace(tag, "").strip()
            if detected_prefix:
                summary = f"{detected_prefix} {clean_parent}"
            elif clean_parent.lower() not in summary.lower():
                summary = f"{summary} ({clean_parent})"
                if len(summary) > 250:
                    summary = summary[:247] + "..."
    except Exception as e:
        print(f"Notice: Could not retrieve parent summary for subtask naming: {e}", file=sys.stderr)

    url = f"{config['JIRA_URL']}/rest/api/2/issue"
    fields = {
        "project": {"key": "ATT"},
        "parent": {"key": parent_key},
        "summary": summary,
        "description": description,
        "issuetype": {"id": "10002"}  # Subtask ID
    }

    payload = {"fields": fields}
    data = ju.jira_request(url, method="POST", payload=payload, role=role)
    new_key = data['key']
    print(f"Sub-task {new_key} created for parent {parent_key}.")

    if add_to_sprint:
        parent_sprint_id = None
        try:
            parent_agile = ju.jira_request(f"{config['JIRA_URL']}/rest/agile/1.0/issue/{parent_key}", role=role)
            parent_sprint = parent_agile.get("fields", {}).get("sprint")
            if parent_sprint and parent_sprint.get("id"):
                parent_sprint_id = parent_sprint["id"]
        except Exception as _exc:
            _log_swallowed_exception("issues_and_releases.create_subtask:368", _exc)

        if parent_sprint_id:
            url_sprint = f"{config['JIRA_URL']}/rest/agile/1.0/sprint/{parent_sprint_id}/issue"
            payload_sprint = {"issues": [new_key]}
            ju.jira_request(url_sprint, method="POST", payload=payload_sprint, role=role)
            print(f"Added {new_key} to parent's sprint (id {parent_sprint_id}).")
        else:
            ju.add_to_active_sprint(new_key, role=role)

    # Initial assignment: default subtasks to agent1
    ju.assign_issue(new_key, "agent1", role=role)

    return new_key

def rank_at_top_of_backlog(issue_key, role="agent1"):
    """Ranks the given issue at the very top of the Jira Agile backlog."""
    config = ju.get_config(role=role)
    base = config['JIRA_URL'].rstrip('/')
    try:
        boards = ju.jira_request(f"{base}/rest/agile/1.0/board", role=role).get("values", [])
        top_key = None
        if boards:
            board_id = boards[0]["id"]
            backlog = ju.jira_request(
                f"{base}/rest/agile/1.0/board/{board_id}/backlog?maxResults=10&fields=summary",
                role=role
            ).get("issues", [])
            for item in backlog:
                if item.get("key") and item.get("key") != issue_key:
                    top_key = item["key"]
                    break
        if not top_key:
            data = ju.jira_request(
                ju.get_search_endpoint(config),
                method="POST",
                payload={
                    "jql": f"project = ATT AND sprint is EMPTY AND issuetype != Sub-task AND key != {issue_key} ORDER BY rank ASC",
                    "maxResults": 1,
                    "fields": ["summary"]
                },
                role=role
            )
            issues = data.get("issues", [])
            if issues:
                top_key = issues[0]["key"]
        if top_key:
            ju.jira_request(
                f"{base}/rest/agile/1.0/issue/rank",
                method="PUT",
                payload={"issues": [issue_key], "rankBeforeIssue": top_key},
                role=role
            )
            print(f"Ranked {issue_key} at the top of the backlog (before {top_key}).")
    except Exception as e:
        print(f"Warning: Could not rank {issue_key} at the top of the backlog: {e}", file=sys.stderr)

ISSUE_TYPE_ALIASES = {
    "feature": "10007",
    "new feature": "10007",
    "story": "10007",
    "bug": "10006",
    "fehler": "10006",
    "verbesserung": "10008",
    "improvement": "10008",
    "epic": "10001",
    "subtask": "10002",
    "sub-task": "10002",
}

def resolve_issuetype_id(issuetype_arg):
    if not issuetype_arg:
        return "10007"
    val = str(issuetype_arg).strip()
    if val.isdigit():
        return val
    return ISSUE_TYPE_ALIASES.get(val.lower(), val)

def sanitize_issue_summary(summary):
    """
    Mandate (Rule 13): Ticket summaries must not contain ticket category or epic in summary,
    while preserving priority prefixes like [Highest], [High], [Medium], [Low], [Lowest].
    """
    priority_tags = []
    remaining = (summary or "").strip()
    while True:
        m = re.match(r'^\[([^\]]+)\]\s*', remaining)
        if not m:
            break
        tag_content = m.group(1).strip()
        if tag_content.lower() in ("highest", "high", "medium", "low", "lowest"):
            priority_tags.append(f"[{tag_content}]")
        remaining = remaining[m.end():].strip()
    if priority_tags and remaining:
        return " ".join(priority_tags) + " " + remaining
    return remaining if remaining else summary

def resolve_valid_epic_key(parent_key, role="agent1"):
    if not parent_key:
        return None
    try:
        config = ju.get_config(role=role)
        url = f"{config['JIRA_URL']}/rest/api/2/issue/{parent_key}?fields=issuetype,parent"
        info = ju.jira_request(url, role=role)
        fields_data = info.get("fields", {})
        itype = fields_data.get("issuetype", {})
        if itype.get("id") == "10001" or itype.get("name", "").lower() == "epic":
            return parent_key
        nested_parent = fields_data.get("parent", {})
        if nested_parent and nested_parent.get("key"):
            return nested_parent.get("key")
        print(f"Warning: '{parent_key}' is not an Epic (type='{itype.get('name')}'); omitting parent field.", file=sys.stderr)
        return None
    except Exception:
        return parent_key

VALID_SEVERITIES = ("critical", "major", "minor", "cosmetic")

BUG_RESOLUTION_STATES = {
    "rejected": ("Rejected", "resolution-rejected"),
    "duplicate": ("Duplicate", "resolution-duplicate"),
    "cannot-reproduce": ("Cannot Reproduce", "resolution-cannot-reproduce"),
    "cannot_reproduce": ("Cannot Reproduce", "resolution-cannot-reproduce"),
    "fixed": ("Fixed", "resolution-fixed"),
}
NON_FIX_RESOLUTION_LABELS = frozenset({
    "resolution-rejected",
    "resolution-duplicate",
    "resolution-cannot-reproduce",
})
FIX_VERIFICATION_EVIDENCE_RE = re.compile(
    r"(?:\bfix[- ]verif|\breproduc|\bregression\s+test|\bverified\s+fix|\broot\s+cause\b|TST-|testDebugUnitTest)",
    re.IGNORECASE,
)


def _is_bug_issue(fields_data):
    if not isinstance(fields_data, dict):
        return False
    itype = fields_data.get("issuetype") or {}
    if itype.get("subtask", False):
        return False
    itype_id = str(itype.get("id", ""))
    itype_name = str(itype.get("name", "")).strip().lower()
    return itype_id == "10006" or itype_name in ("bug", "fehler")


def _extract_comment_body_text(body):
    if isinstance(body, str):
        return body
    if isinstance(body, dict):
        parts = []
        if "text" in body and isinstance(body["text"], str):
            parts.append(body["text"])
        for c in body.get("content") or []:
            parts.append(_extract_comment_body_text(c))
        return " ".join(p for p in parts if p)
    return ""


def _verify_bug_stage5_fix_evidence(parent_key, comment_content, subtask_desc, role="agent2"):
    """REQ-PRO-121.2: Requires fix-verification evidence on Stage 5 [Test] PASS for Bug parents."""
    try:
        config = ju.get_config(role=role)
        base = config["JIRA_URL"].rstrip("/")
        p_info = ju.jira_request(f"{base}/rest/api/2/issue/{parent_key}?fields=issuetype,labels", role=role)
    except Exception:
        return
    if not isinstance(p_info, dict):
        return
    p_fields = p_info.get("fields") or {}
    if not _is_bug_issue(p_fields):
        return
    p_labels = {str(l).strip().lower() for l in (p_fields.get("labels") or [])}
    if p_labels.intersection(NON_FIX_RESOLUTION_LABELS) or "resolution-fixed" in p_labels:
        return
    combined = f"{comment_content or ''}\n{subtask_desc or ''}"
    if not FIX_VERIFICATION_EVIDENCE_RE.search(combined):
        print(
            f"Error: Gate 5 approval rejected for Bug {parent_key}. Stage 5 [Test] verification for a Bug "
            "must include explicit fix-verification evidence (reproduction, regression test, or verified fix) (REQ-PRO-121.2).",
            file=sys.stderr,
        )
        sys.exit(1)


def _verify_bug_ready_for_human_review(issue_key, role="agent1"):
    """REQ-PRO-121.2: Ensures Bug tickets have a non-fix resolution or fix-verification evidence before Final Review (Human)."""
    config = ju.get_config(role=role)
    base = config["JIRA_URL"].rstrip("/")
    info = ju.jira_request(f"{base}/rest/api/2/issue/{issue_key}?fields=labels,comment,subtasks", role=role)
    if not isinstance(info, dict):
        return
    fields = info.get("fields") or {}
    labels = {str(l).strip().lower() for l in (fields.get("labels") or [])}
    if labels.intersection(NON_FIX_RESOLUTION_LABELS) or "resolution-fixed" in labels:
        return
    for st in (fields.get("subtasks") or []):
        st_f = st.get("fields") or {}
        st_sum = str(st_f.get("summary", "")).strip()
        st_stat = str((st_f.get("status") or {}).get("name", "")).strip().lower()
        if re.search(r"^\[(test|verification)(?:\s*-\s*bounce\s*\d+)?\]", st_sum, re.IGNORECASE) and st_stat in ("erledigt", "done", "closed"):
            return
    for c in ((fields.get("comment") or {}).get("comments") or []):
        c_txt = _extract_comment_body_text(c.get("body", ""))
        if "[FINAL REVIEW (AGENT) — PASS]" in c_txt or "[SUP.9 RESOLUTION:" in c_txt or FIX_VERIFICATION_EVIDENCE_RE.search(c_txt):
            return
    print(
        f"Error: Bug {issue_key} cannot advance to 'Final Review (Human)' without fix-verification evidence "
        "or an explicit resolution via 'jira_util.py resolve-bug' (REQ-PRO-121.2).",
        file=sys.stderr,
    )
    sys.exit(1)


def resolve_bug(issue_key, resolution_arg, duplicate_of=None, reason=None, role="agent1", advance_to_human=True):
    """
    REQ-PRO-121.2: Records explicit SUP.9 bug resolution state (Rejected, Duplicate, Cannot Reproduce, Fixed)
    using standardized resolution-* labels, Jira resolution field (when configured in /rest/api/3/resolution),
    and audit comment, preserving REQ-PRO-016 (Human Decision Gate: Erledigt remains human-only).
    """
    norm_res = (resolution_arg or "").strip().lower()
    if norm_res not in BUG_RESOLUTION_STATES:
        print(
            f"Error: Invalid bug resolution '{resolution_arg}'. Must be one of: rejected, duplicate, cannot-reproduce, fixed.",
            file=sys.stderr,
        )
        sys.exit(1)
    display_res, res_label = BUG_RESOLUTION_STATES[norm_res]
    if norm_res == "duplicate" and not (duplicate_of and str(duplicate_of).strip()):
        print("Error: --duplicate-of=<KEY> is required when resolving a bug as 'duplicate'.", file=sys.stderr)
        sys.exit(1)

    config = ju.get_config(role=role)
    base = config["JIRA_URL"].rstrip("/")
    issue = ju.jira_request(f"{base}/rest/api/2/issue/{issue_key}?fields=issuetype,status,labels,comment,subtasks", role=role)
    fields_data = issue.get("fields") or {}
    if not _is_bug_issue(fields_data):
        print(f"Error: resolve-bug applies strictly to Bug issues (got {issue_key}).", file=sys.stderr)
        sys.exit(1)

    if norm_res == "fixed":
        has_evidence = bool(reason and FIX_VERIFICATION_EVIDENCE_RE.search(reason))
        if not has_evidence:
            for c in ((fields_data.get("comment") or {}).get("comments") or []):
                if FIX_VERIFICATION_EVIDENCE_RE.search(_extract_comment_body_text(c.get("body", ""))):
                    has_evidence = True
                    break
        if not has_evidence:
            for st in (fields_data.get("subtasks") or []):
                st_f = st.get("fields") or {}
                if re.search(r"^\[(test|verification)(?:\s*-\s*bounce\s*\d+)?\]", str(st_f.get("summary", "")), re.IGNORECASE) and str((st_f.get("status") or {}).get("name", "")).lower() in ("erledigt", "done", "closed"):
                    has_evidence = True
                    break
        if not has_evidence:
            print(
                f"Error: Resolving Bug {issue_key} as 'Fixed' requires fix-verification evidence "
                "(pass --reason referencing reproduction/regression test or complete Stage 5 [Test]).",
                file=sys.stderr,
            )
            sys.exit(1)

    # Query /rest/api/3/resolution to match native resolution if configured (Jira Cloud may only have 'Fertig')
    matched_jira_res = None
    available_res_names = []
    try:
        res_catalog = ju.jira_request(f"{base}/rest/api/3/resolution", role=role) or []
        for r in res_catalog:
            r_name = str(r.get("name", "")).strip()
            if r_name:
                available_res_names.append(r_name)
                if r_name.lower() == display_res.lower():
                    matched_jira_res = r_name
    except Exception as _exc:
        _log_swallowed_exception("issues_and_releases.resolve_bug:642", _exc)

    existing_labels = list(fields_data.get("labels") or [])
    updated_labels = [l for l in existing_labels if not str(l).strip().lower().startswith("resolution-")]
    updated_labels.append(res_label)
    if duplicate_of:
        dup_lbl = f"duplicate-of-{str(duplicate_of).strip().upper()}"
        if dup_lbl not in updated_labels:
            updated_labels.append(dup_lbl)

    put_fields = {"labels": updated_labels}
    if matched_jira_res:
        put_fields["resolution"] = {"name": matched_jira_res}

    ju.jira_request(f"{base}/rest/api/2/issue/{issue_key}", method="PUT", payload={"fields": put_fields}, role=role)

    comment_lines = [f"[SUP.9 RESOLUTION: {display_res}]"]
    if duplicate_of:
        comment_lines.append(f"* *Duplicate Of*: {str(duplicate_of).strip().upper()}")
    if reason:
        comment_lines.append(f"* *Rationale / Verification*: {reason.strip()}")
    if matched_jira_res:
        comment_lines.append(f"* *Jira Resolution Field*: {matched_jira_res}")
    else:
        avail_str = ", ".join(available_res_names) if available_res_names else "none"
        comment_lines.append(f"* *Label Recorded*: `{res_label}` (Jira global resolutions available: {avail_str})")
    ju.add_comment(issue_key, "\n".join(comment_lines), role=role)

    cur_status = str((fields_data.get("status") or {}).get("name", "")).strip().lower()
    if advance_to_human and cur_status not in ("final review (human)", "erledigt", "closed", "done"):
        ju.transition_issue(issue_key, "final review (human)", role=role, inject_context=False, allow_direct_human_review=True)
    print(f"BUG_RESOLVED: {issue_key} -> {display_res} (label={res_label}, jira_resolution={matched_jira_res or 'label-only'}).")
    return {"key": issue_key, "resolution": display_res, "label": res_label, "jira_resolution": matched_jira_res}


def _split_priority_and_process_escape_core(summary):
    """Extracts leading priority tags and the normalized core summary for process-escape Bugs."""
    sanitized = sanitize_issue_summary(summary).strip()
    m = re.match(r'^((?:\[(?:highest|high|medium|low|lowest)\]\s*)+)(.*)$', sanitized, re.IGNORECASE)
    priority_prefix = m.group(1).strip() if m else ""
    body = (m.group(2) if m else sanitized).strip()
    core = re.sub(r'^process-escape:\s*', '', body, flags=re.IGNORECASE).strip()
    if not core:
        core = body or sanitized or str(summary or "").strip()
    return priority_prefix, core


def create_process_escape_bug(summary, description, severity="major", source="tier2", ticket_key=None, parent_epic="ATT-232", role="agent2"):
    """
    REQ-PRO-121.4: Creates (or deduplicates via Cloud v3 paged_jql_search) a Bug (10006)
    labeled 'process-escape' for gate REVISIONs or Tier-2 CI failures (Rule 5 compliant).
    """
    sev_clean = str(severity or "major").strip().lower()
    if sev_clean not in VALID_SEVERITIES:
        print(f"Error: Invalid severity '{severity}'. Must be one of: {', '.join(VALID_SEVERITIES)}.", file=sys.stderr)
        sys.exit(1)

    priority_prefix, core_summary = _split_priority_and_process_escape_core(summary)
    # Use non-bracketed prefix so create_issue() -> sanitize_issue_summary() (Rule 13) preserves it verbatim.
    clean_summary = f"{priority_prefix} Process-Escape: {core_summary}".strip() if priority_prefix else f"Process-Escape: {core_summary}"

    config = ju.get_config(role=role)
    escaped_phrase = core_summary.replace('"', '\\"')
    jql = f'project = ATT AND issuetype = Bug AND status != "Erledigt" AND labels = "process-escape" AND summary ~ "\\"{escaped_phrase}\\""'
    existing = ju.paged_jql_search(jql, ["summary", "status", "labels"], role=role, config=config, max_total=10)
    for item in existing:
        existing_raw = str((item.get("fields") or {}).get("summary", "")).strip()
        _, existing_core = _split_priority_and_process_escape_core(existing_raw)
        if clean_summary.lower() == existing_raw.lower() or existing_core.lower() == core_summary.lower():
            ex_key = item.get("key")
            print(f"Deduplicated existing process-escape Bug: {ex_key}")
            return ex_key, False

    labels = ["process-escape", f"escape-{str(source or 'tier2').strip().lower()}"]
    if ticket_key:
        labels.append(f"source-{str(ticket_key).strip().upper()}")

    new_key = ju.create_issue(
        summary=clean_summary,
        description=description,
        issuetype_id="10006",
        parent_key=parent_epic,
        role=role,
        add_to_sprint=False,
        labels=labels,
        rank_top=True,
        severity=sev_clean,
    )
    print(f"Created process-escape Bug: {new_key}")
    return new_key, True


def link_issues(from_key, to_key, link_type="Relates", role="coordinator"):
    """Create a native Jira issueLink where from_key <type.outward> to_key (in Jira REST API, inwardIssue gets type.outward pointing to outwardIssue)."""
    config = ju.get_config(role=role)
    url = f"{config['JIRA_URL']}/rest/api/2/issueLink"
    payload = {
        "type": {"name": link_type},
        "inwardIssue": {"key": from_key},
        "outwardIssue": {"key": to_key},
    }
    ju.jira_request(url, method="POST", payload=payload, role=role)
    print(f"Linked {from_key} -> {to_key} ({link_type}).")
    return True


def _auto_revert_verified_specs(ticket_key, defect_key=None, reason=None, repo_root=None):
    """Safely reverts [Verified] REQ/TST specs linked to ticket_key back to [Implemented] (ATT-9516)."""
    if ju._gov_revert_verified_specs_for_ticket is None:
        return None
    effective_root = repo_root or os.path.abspath(os.path.join(ju._tools_dir, ".."))
    try:
        res = ju._gov_revert_verified_specs_for_ticket(
            ticket_key,
            defect_key=defect_key,
            reason=reason,
            repo_root=effective_root,
            sync_indexes=True,
        )
    except Exception as exc:
        print(f"Warning: Auto-revert check for {ticket_key} failed: {exc}", file=sys.stderr)
        return None
    reverted_all = (res.get("reverted_reqs") or []) + (res.get("reverted_tsts") or [])
    if reverted_all:
        print(
            f"Auto-reverted {len(reverted_all)} [Verified] spec(s) for {ticket_key} to [Implemented] "
            f"(defect={res.get('defect_label')}): {', '.join(reverted_all)}"
        )
    return res


def _parse_jira_timestamp_utc(ts_str):
    """Parses Jira ISO-8601 timestamp string into timezone-aware UTC datetime, or None."""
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
        parsed = ju.datetime.fromisoformat(s)
        if parsed.tzinfo is None:
            parsed = parsed.replace(tzinfo=timezone.utc)
        return parsed.astimezone(timezone.utc)
    except ValueError:
        return None


def _maybe_auto_revert_on_followup_bug(
    orig_key,
    bug_key,
    severity,
    acceptance_window_days=DEFAULT_ACCEPTANCE_REVERT_WINDOW_DAYS,
    repo_root=None,
    role="agent1",
    now_utc=None,
    orig_issue=None,
):
    """
    ATT-9516 / REQ-PRO-142.2:
    When a severity-major or severity-critical Bug is filed with --follow-up-of=<orig_key>
    against a ticket accepted within `acceptance_window_days`, automatically reverts linked
    [Verified] REQ/TST specifications back to [Implemented] and links the bug.
    """
    if not orig_key or str(severity or "").strip().lower() not in ("major", "critical"):
        return None
    if orig_issue is None:
        config = ju.get_config(role=role)
        url = f"{config['JIRA_URL']}/rest/api/2/issue/{orig_key}?fields=status,resolutiondate,updated,summary"
        try:
            orig_issue = ju.jira_request(url, role=role)
        except (StopIteration, Exception):
            return None
    if not isinstance(orig_issue, dict):
        return None
    fields = orig_issue.get("fields") or {}
    st_name = str((fields.get("status") or {}).get("name") or "").strip().lower()
    if st_name not in ju.ACCEPTED_RELEASE_STATUSES:
        return None

    accepted_dt = _parse_jira_timestamp_utc(fields.get("resolutiondate") or fields.get("updated"))
    if accepted_dt is not None and acceptance_window_days is not None:
        ref_now = now_utc or ju.datetime.now(timezone.utc)
        age_days = (ref_now - accepted_dt).total_seconds() / 86400.0
        if age_days > float(acceptance_window_days):
            print(
                f"Note: {orig_key} was accepted {age_days:.1f}d ago (> {acceptance_window_days}d window); "
                f"skipping automatic REQ/TST revert for {bug_key}."
            )
            return None

    res = _auto_revert_verified_specs(
        orig_key,
        defect_key=bug_key,
        reason=f"Severity-{severity} follow-up bug {bug_key} filed against accepted ticket {orig_key}",
        repo_root=repo_root,
    )
    if res:
        reverted_ids = (res.get("reverted_reqs") or []) + (res.get("reverted_tsts") or [])
        if reverted_ids:
            ju.add_comment(
                orig_key,
                f"Auto-reverted [Verified] spec(s) to [Implemented] due to follow-up severity-{severity} bug "
                f"{bug_key}: {', '.join(reverted_ids)} (ATT-9516).",
                role=role,
            )
    return res


def extract_commit_ticket_keys(from_ref, to_ref="HEAD", repo_root=None):
    """
    Extracts primary ATT-XXXX ticket keys from non-merge commit subjects in <from_ref>..<to_ref>.
    For subjects starting with 'ATT-XXXX[,/&+ ...]: ...', extracts only the leading subject key(s)
    so cross-references inside ceremony commit titles (e.g. 'ATT-9959: Record ATT-9958 ...') do not
    falsely block releases.
    """
    effective_root = repo_root or os.path.abspath(os.path.join(ju._tools_dir, ".."))
    out = subprocess.check_output(
        ["git", "-C", effective_root, "log", "--no-merges", "--format=%s", f"{from_ref}..{to_ref}"],
        text=True,
        stderr=subprocess.PIPE,
        timeout=60,
    )
    keys = []
    seen = set()
    leading_re = re.compile(r"^\s*((?:ATT-\d+\s*[,/&+]\s*)*ATT-\d+)\s*:")
    any_key_re = re.compile(r"\b(ATT-\d+)\b")
    for line in out.splitlines():
        subj = line.strip()
        if not subj:
            continue
        m_lead = leading_re.match(subj)
        candidates = any_key_re.findall(m_lead.group(1)) if m_lead else any_key_re.findall(subj)
        for k in candidates:
            if k not in seen:
                seen.add(k)
                keys.append(k)
    return keys


def resolve_latest_release_tag(to_ref="HEAD", repo_root=None):
    """Resolves the latest V* release tag reachable from `to_ref`."""
    effective_root = repo_root or os.path.abspath(os.path.join(ju._tools_dir, ".."))
    return subprocess.check_output(
        ["git", "-C", effective_root, "describe", "--tags", "--abbrev=0", "--match", "V*", to_ref],
        text=True,
        stderr=subprocess.PIPE,
        timeout=30,
    ).strip()


def check_release_acceptance(
    from_ref=None,
    to_ref="HEAD",
    repo_root=None,
    role="coordinator",
    issue_fetcher=None,
    print_output=True,
    offline=False,
):
    """
    ATT-9516 / REQ-PRO-142.1 & ATT-10792 / REQ-PRO-170.3:
    Hard release gate ensuring every product ticket in `<from_ref>..<to_ref>` is in terminal
    human-accepted Jira status (`Erledigt` / `Done` / `Closed`) and no OPEN row in
    `docs/releases/*/sys_verification_record.md` references an `Erledigt` `human-execution`
    systemtest ticket. Ceremony `Review & Retro` / `Wochen Review & Retro` tickets and
    container `ATT-232` are ignored; missing or non-accepted product tickets (including
    `Final Review (Human)` or `Abgelehnt`) block the release.
    Returns `(passed: bool, report: dict)`.
    """
    effective_root = repo_root or os.path.abspath(os.path.join(ju._tools_dir, ".."))
    resolved_from = from_ref.strip() if from_ref and from_ref.strip() else resolve_latest_release_tag(to_ref=to_ref, repo_root=effective_root)
    ticket_keys = extract_commit_ticket_keys(resolved_from, to_ref=to_ref, repo_root=effective_root)

    if ju._tools_dir not in sys.path:
        sys.path.insert(0, ju._tools_dir)
    try:
        from tools import verify_requirement_governance as _vrg
    except ImportError:
        import verify_requirement_governance as _vrg

    sync_fetcher = issue_fetcher
    if sync_fetcher is None and not offline and _vrg._has_repo_jira_config(effective_root, role=role):
        def _sync_issue_fetcher(keys):
            cfg = ju.get_config(role=role)
            res = []
            for idx in range(0, len(keys), 50):
                chunk = keys[idx : idx + 50]
                jql = f"key in ({', '.join(chunk)})"
                res.extend(ju.paged_jql_search(jql, ["summary", "status", "labels"], role=role, config=cfg) or [])
            return res
        sync_fetcher = _sync_issue_fetcher

    sync_ok, sync_diag = _vrg.verify_sys_verification_record_sync(
        repo_root=effective_root,
        issue_fetcher=sync_fetcher,
        role=role,
        offline=offline,
    )
    sync_blocked = []
    if not sync_ok:
        for msg in sync_diag:
            m_ref = re.search(r":\s*(SYS-VRF-\d+)\b.*?\b(ATT-\d+)\b", msg)
            sync_blocked.append({
                "key": m_ref.group(2) if m_ref else "SYS-VRF",
                "status": f"OPEN_IN_SYS_VERIFICATION_RECORD ({m_ref.group(1)})" if m_ref else "OPEN_IN_SYS_VERIFICATION_RECORD",
                "summary": msg,
                "issuetype": "Systemtest (human-execution)",
            })

    if not ticket_keys:
        passed = sync_ok
        report = {
            "passed": passed,
            "from_ref": resolved_from,
            "to_ref": to_ref,
            "total_tickets": len(sync_blocked),
            "accepted_tickets": [],
            "ignored_ceremony_keys": [],
            "blocked_tickets": sync_blocked,
            "sys_verification_sync": {"passed": sync_ok, "diagnostics": sync_diag},
        }
        if print_output:
            if passed:
                print(f"PASS: Zero product tickets in range '{resolved_from}..{to_ref}' and SYS.5 verification record is in sync.")
            else:
                print(
                    f"BLOCKED: SYS.5 verification record drift detected in '{resolved_from}..{to_ref}':",
                    file=sys.stderr,
                )
                for b in sync_blocked:
                    print(f"  - {b['summary']}", file=sys.stderr)
        return passed, report

    issues_by_key = {}
    if issue_fetcher is not None:
        fetched = issue_fetcher(ticket_keys) or []
        for iss in fetched:
            if isinstance(iss, dict) and iss.get("key"):
                issues_by_key[iss["key"]] = iss
    else:
        config = ju.get_config(role=role)
        for idx in range(0, len(ticket_keys), 50):
            chunk = ticket_keys[idx : idx + 50]
            jql = f"key in ({', '.join(chunk)})"
            fetched = ju.paged_jql_search(jql, ["summary", "status", "issuetype", "labels"], role=role, config=config)
            for iss in (fetched or []):
                if isinstance(iss, dict) and iss.get("key"):
                    issues_by_key[iss["key"]] = iss

    accepted_tickets = []
    ignored_ceremony_keys = []
    blocked_tickets = []

    for key in ticket_keys:
        if key == "ATT-232":
            ignored_ceremony_keys.append(key)
            continue
        iss = issues_by_key.get(key)
        if not iss:
            blocked_tickets.append({
                "key": key,
                "status": "MISSING_IN_JIRA",
                "summary": "Ticket not returned by Jira query",
                "issuetype": "Unknown",
            })
            continue
        if ju.is_ceremony_retro_ticket(iss):
            ignored_ceremony_keys.append(key)
            continue
        fields = iss.get("fields") or {}
        status_name = str((fields.get("status") or {}).get("name") or "Unknown").strip()
        summary = str(fields.get("summary") or "").strip()
        itype_name = str((fields.get("issuetype") or {}).get("name") or "").strip()
        if status_name.lower() in ju.ACCEPTED_RELEASE_STATUSES:
            accepted_tickets.append({"key": key, "status": status_name, "summary": summary})
        else:
            blocked_tickets.append({
                "key": key,
                "status": status_name,
                "summary": summary,
                "issuetype": itype_name,
            })

    if sync_blocked:
        blocked_tickets.extend(sync_blocked)

    passed = len(blocked_tickets) == 0
    report = {
        "passed": passed,
        "from_ref": resolved_from,
        "to_ref": to_ref,
        "total_tickets": len(accepted_tickets) + len(blocked_tickets),
        "accepted_tickets": accepted_tickets,
        "ignored_ceremony_keys": ignored_ceremony_keys,
        "blocked_tickets": blocked_tickets,
        "sys_verification_sync": {"passed": sync_ok, "diagnostics": sync_diag},
    }
    if print_output:
        if passed:
            print(
                f"PASS: All {len(accepted_tickets)} product ticket(s) in '{resolved_from}..{to_ref}' "
                f"are human-accepted (Erledigt) [ignored {len(ignored_ceremony_keys)} ceremony ticket(s)]."
            )
        else:
            print(
                f"BLOCKED: {len(blocked_tickets)}/{report['total_tickets']} product ticket(s) in "
                f"'{resolved_from}..{to_ref}' are NOT human-accepted ('Erledigt'):",
                file=sys.stderr,
            )
            for b in blocked_tickets:
                print(f"  - {b['key']} [{b['status']}] ({b['issuetype']}): {b['summary']}", file=sys.stderr)
    return passed, report


def create_issue(summary, description, issuetype_id="10007", parent_key=None, role="agent1", add_to_sprint=False, fix_version=None, priority=None, labels=None, rank_top=True, points=None, severity=None, follow_up_of=None, beifang_of=None, acceptance_window_days=DEFAULT_ACCEPTANCE_REVERT_WINDOW_DAYS, repo_root=None, tier=None, epic_color=None):
    if follow_up_of and beifang_of:
        print(
            "Error: --follow-up-of and --beifang-of are mutually exclusive; specify only one.",
            file=sys.stderr,
        )
        sys.exit(1)

    if description.startswith("@") and os.path.exists(description[1:]):
        with open(description[1:], "r", encoding="utf-8") as f:
            description = f.read()

    issuetype_id = resolve_issuetype_id(issuetype_id)
    summary = sanitize_issue_summary(summary)

    # REQ-PRO-063.1: Mandatory severity check for Bugs (10006)
    labels_list = []
    if labels:
        if isinstance(labels, str):
            labels_list = [l.strip() for l in labels.split(",") if l.strip()]
        else:
            labels_list = list(labels)

    if issuetype_id == "10006":
        existing_sev = None
        for l in labels_list:
            if l.lower().startswith("severity-"):
                candidate = l.lower().replace("severity-", "").strip()
                if candidate in VALID_SEVERITIES:
                    existing_sev = candidate
                    break

        chosen_sev = severity or existing_sev
        if not chosen_sev:
            print(
                f"Error: Severity is mandatory when creating a Bug (10006). Specify --severity=[{'|'.join(VALID_SEVERITIES)}].",
                file=sys.stderr,
            )
            sys.exit(1)

        sev_clean = str(chosen_sev).strip().lower()
        if sev_clean not in VALID_SEVERITIES:
            print(
                f"Error: Invalid severity '{chosen_sev}'. Must be one of: {', '.join(VALID_SEVERITIES)}.",
                file=sys.stderr,
            )
            sys.exit(1)

        # REQ-PRO-092.6: Crash/ANR severity rubric guard
        crash_anr_pattern = re.compile(
            r"\b(?:crash(?:es|ed|ing)?|anr|fatal exception|sigsegv|nullpointerexception)\b",
            re.IGNORECASE,
        )
        if crash_anr_pattern.search(f"{summary} {description}"):
            if sev_clean in ("minor", "cosmetic"):
                print(
                    f"Error: Bugs originating from crashes or ANRs must be assigned at least 'major' or 'critical' severity (got '{sev_clean}'). See Bug Severity Rubric in docs/project_governance.md (REQ-PRO-092.6).",
                    file=sys.stderr,
                )
                sys.exit(1)

        sev_label = f"severity-{sev_clean}"
        if sev_label not in labels_list:
            labels_list.append(sev_label)
        if f"**Severity**: {sev_clean.capitalize()}" not in description:
            description = f"{description.rstrip()}\n\n**Severity**: {sev_clean.capitalize()}"
    elif severity:
        sev_clean = str(severity).strip().lower()
        if sev_clean in VALID_SEVERITIES:
            sev_label = f"severity-{sev_clean}"
            if sev_label not in labels_list:
                labels_list.append(sev_label)

    if follow_up_of:
        if "po-review-followup" not in labels_list:
            labels_list.append("po-review-followup")
    elif beifang_of:
        if "review-beifang" not in labels_list:
            labels_list.append("review-beifang")

    resolved_tier = ju.normalize_risk_tier(tier) if tier else ju.extract_risk_tier_from_labels(labels_list)
    if tier:
        labels_list = [l for l in labels_list if str(l).strip().lower() not in ju.VALID_RISK_TIERS]
        labels_list.append(resolved_tier)

    labels = labels_list if labels_list else None

    config = ju.get_config(role=role)
    url = f"{config['JIRA_URL']}/rest/api/2/issue"
    fields = {
        "project": {"key": "ATT"},
        "summary": summary,
        "description": description,
        "issuetype": {"id": issuetype_id}
    }
    if resolved_tier and not ju.is_datacenter(config):
        fields[ju.RISK_TIER_FIELD_ID] = ju.format_risk_tier_field_value(resolved_tier)
    valid_epic_key = ju.resolve_valid_epic_key(parent_key, role=role) if parent_key else None
    if valid_epic_key:
        if ju.is_datacenter(config):
            fields[ju.get_epic_link_field(config)] = valid_epic_key
        else:
            fields["parent"] = {"key": valid_epic_key}
    if fix_version:
        fields["fixVersions"] = [{"name": fix_version}]
    if priority:
        fields["priority"] = {"name": priority}
    if labels:
        if isinstance(labels, str):
            labels = [l.strip() for l in labels.split(",") if l.strip()]
        fields["labels"] = labels
    if epic_color and str(issuetype_id) == "10001":
        fields["customfield_10017"] = str(epic_color).strip()
    if points is not None:
        val, _ = ju.validate_story_points(points)
        if val is not None:
            fields[ju.STORY_POINTS_FIELD] = val
            if val == float(ju.PO_DECISION_ANALYSIS_SP):
                print(
                    f"NOTE: Creating an {ju.PO_DECISION_ANALYSIS_SP} SP ticket — per Rule 8.3, 8 SP tickets MUST be discussed with the PO at creation time (keep as 8 SP vs. split)."
                )

    payload = {"fields": fields}
    data = ju.jira_request(url, method="POST", payload=payload, role=role)
    new_key = data['key']
    print(f"Issue {new_key} created.")

    if rank_top:
        ju.rank_at_top_of_backlog(new_key, role=role)

    if follow_up_of:
        try:
            link_issues(new_key, follow_up_of, link_type="Follow-up", role=role)
        except StopIteration:
            raise
        except Exception as exc:
            print(
                f"Warning: 'Follow-up' link type rejected ({exc}); falling back to 'Relates' for {new_key} -> {follow_up_of}.",
                file=sys.stderr,
            )
            link_issues(new_key, follow_up_of, link_type="Relates", role=role)
        orig_issue_snapshot = None
        if str(issuetype_id) == "10006" and sev_clean in ("major", "critical"):
            snap_url = f"{config['JIRA_URL']}/rest/api/2/issue/{follow_up_of}?fields=status,resolutiondate,updated,summary"
            try:
                orig_issue_snapshot = ju.jira_request(snap_url, role=role)
            except (StopIteration, Exception):
                orig_issue_snapshot = None
        itype_label = {"10006": "Bug", "10007": "Feature", "10008": "Verbesserung"}.get(str(issuetype_id), str(issuetype_id))
        ju.add_comment(
            follow_up_of,
            f"PO Review Follow-Up linked: {new_key} [{itype_label}] — {summary} (po-review-followup).",
            role=role,
        )
        if str(issuetype_id) == "10006" and sev_clean in ("major", "critical"):
            ju._maybe_auto_revert_on_followup_bug(
                orig_key=follow_up_of,
                bug_key=new_key,
                severity=sev_clean,
                acceptance_window_days=acceptance_window_days,
                repo_root=repo_root,
                role=role,
                orig_issue=orig_issue_snapshot,
            )
    elif beifang_of:
        try:
            link_issues(new_key, beifang_of, link_type="Beifang", role=role)
        except StopIteration:
            raise
        except Exception as exc:
            print(
                f"Warning: Could not create 'Beifang' link between {new_key} and {beifang_of} ({exc}); keeping label 'review-beifang'.",
                file=sys.stderr,
            )

    if add_to_sprint:
        if role in ("agent1", "agent2", "coordinator"):
            print("Error: Agents must not move tickets to sprints! Only the human user assigns tickets to sprints during Sprint-Start Screening.", file=sys.stderr)
            sys.exit(1)
        ju.add_to_active_sprint(new_key, role=role)

    return new_key

def add_to_active_sprint(issue_key, role="agent1"):
    config = ju.get_config(role=role)
    boards = ju.jira_request(f"{config['JIRA_URL']}/rest/agile/1.0/board", role=role)["values"]
    board_id = boards[0]["id"]
    active_sprint = ju.resolve_active_sprint(board_id, role=role)
    if not active_sprint:
        print("No active sprint found.")
        return
    sprint_id = active_sprint["id"]
    if int(sprint_id) in ju.PROTECTED_PSEUDO_SPRINT_IDS:
        print(f"Error: Refusing to add {issue_key} to protected pseudo-sprint '{active_sprint.get('name')}' (ID {sprint_id}).", file=sys.stderr)
        sys.exit(1)
    url = f"{config['JIRA_URL']}/rest/agile/1.0/sprint/{sprint_id}/issue"
    payload = {"issues": [issue_key]}
    ju.jira_request(url, method="POST", payload=payload, role=role)
    print(f"Added {issue_key} to active sprint '{active_sprint['name']}' (id {sprint_id}).")

def fetch_all_sprint_issues(base, sprint_id, fields_csv, role="agent1"):
    """Paginates /rest/agile/1.0/sprint/{sprint_id}/issue across startAt pages (ATT-6289)."""
    base_url = (base or "").rstrip("/")
    all_issues = []
    start_at = 0
    while True:
        url = f"{base_url}/rest/agile/1.0/sprint/{sprint_id}/issue?fields={fields_csv}&startAt={start_at}&maxResults=100"
        res = ju.jira_request(url, role=role) or {}
        batch = res.get("issues") or []
        all_issues.extend(batch)
        raw_total = res.get("total")
        total = int(raw_total) if raw_total is not None else len(all_issues)
        if not batch or len(all_issues) >= total:
            break
        start_at += len(batch)
    return all_issues

def _is_bare_retro_summary(summary, sprint_short_id, sprint_name=""):
    """
    Return True when an existing per-Schicht retro summary is a bare/generic title
    (e.g., 'Review & Retro') lacking the active sprint/Schicht identifier (REQ-PRO-139.2).
    """
    s = (summary or "").strip()
    if not s:
        return True
    s_low = s.lower()
    if sprint_short_id and sprint_short_id.lower() in s_low:
        return False
    if sprint_name and sprint_name.lower() in s_low:
        return False
    if re.search(r"\b20\d{2}[-_.]\d{2}", s) or re.search(r"\bSprint\s+\d+", s, re.IGNORECASE):
        return False
    return bool(
        re.match(
            r"^\s*(?:sprint\s+)?(?:review\s*(?:&|and)\s*)?retro(?:spective)?\s*[-–—:]?\s*(?:\((?:auto(?:mated)?|sprint|schicht)\))?\s*$",
            s,
            re.IGNORECASE,
        )
    )


def ensure_retro_ticket(role="agent1"):
    """
    Checks whether a 'Review & Retro' ticket exists in the active sprint.
    If an existing Jira-automation ceremony ticket has a bare/generic summary without the
    active sprint/Schicht name, normalizes it idempotently to 'Review & Retro - Schicht <SPRINT_NAME>'.
    If Jira's automation failed to create one, creates 'Review & Retro - Schicht <SPRINT_NAME>'
    (Verbesserung, Epic ATT-232) and adds it to the active sprint.
    """
    config = ju.get_config(role=role)
    base = config['JIRA_URL'].rstrip('/')
    boards = ju.jira_request(f"{base}/rest/agile/1.0/board", role=role)["values"]
    if not boards:
        print("Error: No Agile board found.", file=sys.stderr)
        sys.exit(1)
    board_id = boards[0]["id"]
    active_sprint = ju.resolve_active_sprint(board_id, role=role)
    if not active_sprint:
        print("Error: No active sprint found.", file=sys.stderr)
        sys.exit(1)

    sprint_id = active_sprint["id"]
    sprint_name = active_sprint["name"].strip()
    sprint_short_id = re.sub(r'(?i)^(?:sprint|schicht)\s+', '', sprint_name).strip()
    display_sprint = f"Schicht {sprint_short_id}"
    normalized_summary = f"Review & Retro - {display_sprint}"

    issues = ju.fetch_all_sprint_issues(
        base,
        sprint_id,
        f"summary,status,issuetype,labels,{ju.STORY_POINTS_FIELD}",
        role=role
    )

    total_sp = 0.0
    unestimated_sp = 0
    for issue in issues:
        itype = issue.get("fields", {}).get("issuetype", {}).get("name", "")
        if itype.lower() in ("sub-task", "subtask"):
            continue
        sp = issue.get("fields", {}).get(ju.STORY_POINTS_FIELD)
        if sp is not None:
            try:
                total_sp += float(sp)
            except (ValueError, TypeError) as _exc:
                _log_swallowed_exception("issues_and_releases.ensure_retro_ticket:1344", _exc)
        else:
            unestimated_sp += 1
    total_sp_disp = int(total_sp) if total_sp.is_integer() else total_sp
    print(f"Active Sprint Story Points: {total_sp_disp} SP ({unestimated_sp} unestimated)")

    def _handle_existing_retro(issue):
        summary = issue.get("fields", {}).get("summary", "")
        status = issue.get("fields", {}).get("status", {}).get("name", "Unknown")
        existing_lbls = {str(l).strip().lower() for l in (issue.get("fields", {}).get("labels") or []) if str(l).strip()}
        if "ceremony" not in existing_lbls:
            ju.add_label(issue["key"], ["ceremony"], role=role)
        if _is_bare_retro_summary(summary, sprint_short_id, sprint_name):
            ju.update_issue_summary(issue["key"], normalized_summary, role=role)
            print(
                f"Normalized bare Review & Retro summary for {issue['key']} in {display_sprint} "
                f"(id {sprint_id}): '{summary.strip()}' -> '{normalized_summary}' [{status}]"
            )
        else:
            print(f"Review & Retro ticket already exists in {display_sprint} (id {sprint_id}): {issue['key']} — {summary} [{status}]")
        return issue["key"]

    # Pass 1: Match dedicated 'Review & Retro' ceremony ticket summary specifically (ATT-5829, ATT-9800)
    for issue in issues:
        if ju.is_per_schicht_retro_ceremony_ticket(issue, allow_fallback=False):
            return _handle_existing_retro(issue)

    # Pass 2: Fallback to standalone Retrospective title if not a regular ticket referencing 'Retro' mid-sentence
    for issue in issues:
        if ju.is_per_schicht_retro_ceremony_ticket(issue, allow_fallback=True):
            return _handle_existing_retro(issue)

    summary = normalized_summary
    initial_desc = (
        f"h2. Sprint Review & Retrospective - {display_sprint}\n"
        f"*Sprint*: {sprint_short_id} (id {sprint_id})\n"
        f"*Branch*: sprint/{sprint_short_id} -> develop\n"
    )
    labels = ["ceremony", "process", "retro", "review", f"sprint-{sprint_short_id}"]
    new_key = ju.create_issue(
        summary=summary,
        description=initial_desc,
        issuetype_id="Verbesserung",
        parent_key="ATT-232",
        role=role,
        add_to_sprint=False,
        labels=labels,
        rank_top=False,
        points=1.0
    )
    ju.add_to_active_sprint(new_key, role=role)
    final_desc = (
        f"h2. Sprint Review & Retrospective - {display_sprint}\n"
        f"*Deliverable*: docs/engineering/retros/Sprint_Review_and_Retro_{new_key}.md\n"
        f"*Branch*: sprint/{sprint_short_id} -> develop\n"
    )
    ju.update_issue_description(new_key, final_desc, role=role)
    print(f"Created Review & Retro ticket {new_key} for {display_sprint} (id {sprint_id}).")
    return new_key

