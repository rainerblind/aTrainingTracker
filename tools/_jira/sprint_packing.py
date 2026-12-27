"""Modularized Jira subsystem `sprint_packing` behind `tools/jira_util.py`."""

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
DEFAULT_MAX_PROCESS_LANES = ju.DEFAULT_MAX_PROCESS_LANES

def add_label(issue_key, labels_to_add, role="coordinator"):
    """Appends one or more labels to an issue idempotently without removing existing labels."""
    if isinstance(labels_to_add, str):
        parsed = [x.strip() for x in labels_to_add.split(",") if x.strip()]
    else:
        parsed = [str(x).strip() for x in labels_to_add if str(x).strip()]
    if not parsed:
        print("Error: At least one non-empty label is required.", file=sys.stderr)
        sys.exit(1)
    config = ju.get_config(role=role)
    base = config['JIRA_URL'].rstrip('/')
    issue = ju.jira_request(f"{base}/rest/api/2/issue/{issue_key}?fields=labels", role=role)
    existing = list(issue.get("fields", {}).get("labels") or [])
    merged = list(existing)
    added = []
    for lbl in parsed:
        if lbl not in merged:
            merged.append(lbl)
            added.append(lbl)
    if not added:
        print(f"{issue_key} already has label(s): {', '.join(parsed)}.")
        return existing
    ju.jira_request(
        f"{base}/rest/api/2/issue/{issue_key}",
        method="PUT",
        payload={"fields": {"labels": merged}},
        role=role,
    )
    print(f"Added label(s) {', '.join(added)} to {issue_key}.")
    return merged


def _is_po_queue_sprint(sprint_id=None, sprint_name=None):
    if sprint_id is not None:
        try:
            if int(sprint_id) == ju.PO_RELEASED_QUEUE_SPRINT_ID:
                return True
        except (ValueError, TypeError) as _exc:
            _log_swallowed_exception("sprint_packing._is_po_queue_sprint:39", _exc)
    if sprint_name and str(sprint_name).strip().lower() == ju.PO_RELEASED_QUEUE_NAME.lower():
        return True
    return False


def move_issues_to_sprint_guarded(target_sprint_id, issue_keys, role="coordinator", cutoff_return=False, source_sprint_id=None, wip_carryover=False):
    """
    Moves issues between sprints under ATT-8030 / SUP.10.BP4 tamper protection:
    - 'agent1' and 'agent2' cannot modify sprint memberships manually.
    - Agents/Coordinator MUST NEVER promote backlog issues into 'Vom PO Freigegeben' (ID 447).
    - Coordinator may return untouched 'Zu erledigen' issues into ID 447 (`cutoff_return=True`).
    - Coordinator may roll in-flight WIP across Schichten (`wip_carryover=True`) from an execution sprint
      into the target Schicht without pausing worktrees (`Rule 2.2`).
    - Coordinator may archive completed `Final Review (Human)` items into 'Bereit für PO Abnahme' (ID 453)
      or `human-execution` items into 'Bereit für PO Systemtest' (ID 454).
    """
    if role in ("agent1", "agent2"):
        print("Error: agent1/agent2 cannot assign or move tickets across sprints; only coordinator/human operations are permitted.", file=sys.stderr)
        sys.exit(1)
    if not issue_keys:
        return []
    target_id_int = int(target_sprint_id)
    if target_id_int == ju.PO_RELEASED_QUEUE_SPRINT_ID:
        if not cutoff_return or role != "coordinator" or not source_sprint_id or int(source_sprint_id) == ju.PO_RELEASED_QUEUE_SPRINT_ID:
            print(
                f"Error: Adding Backlog tickets into '{ju.PO_RELEASED_QUEUE_NAME}' (ID {ju.PO_RELEASED_QUEUE_SPRINT_ID}) "
                "is strictly forbidden for AI agents (ATT-8030 Three-Tier Board Guard).",
                file=sys.stderr,
            )
            sys.exit(1)
    elif target_id_int in (ju.PO_REVIEW_QUEUE_SPRINT_ID, ju.PO_SYSTEMTEST_QUEUE_SPRINT_ID):
        if role != "coordinator":
            print(f"Error: Only coordinator/human may move issues into pseudo-sprint ID {target_id_int}.", file=sys.stderr)
            sys.exit(1)
    elif role != "human":
        if wip_carryover:
            if (
                role != "coordinator"
                or not source_sprint_id
                or int(source_sprint_id) in ju.PROTECTED_PSEUDO_SPRINT_IDS
                or int(source_sprint_id) == target_id_int
            ):
                print(
                    "Error: WIP carryover is restricted to '--as coordinator' from a non-protected execution sprint to a distinct Schicht sprint.",
                    file=sys.stderr,
                )
                sys.exit(1)
        elif not source_sprint_id or int(source_sprint_id) != ju.PO_RELEASED_QUEUE_SPRINT_ID:
            # Target is an active sprint: only permitted via pack-sprint from PO queue (source_sprint_id == 447)
            print(
                "Error: Moving raw Backlog tickets directly into active sprints is strictly forbidden for AI agents (REQ-PRO-105.2). "
                f"Tickets must be placed into '{ju.PO_RELEASED_QUEUE_NAME}' (ID {ju.PO_RELEASED_QUEUE_SPRINT_ID}) by the Product Owner first.",
                file=sys.stderr,
            )
            sys.exit(1)
    config = ju.get_config(role=role)
    base = config['JIRA_URL'].rstrip('/')
    keys_list = list(issue_keys)
    for idx in range(0, len(keys_list), 50):
        batch = keys_list[idx:idx + 50]
        ju.jira_request(
            f"{base}/rest/agile/1.0/sprint/{target_id_int}/issue",
            method="POST",
            payload={"issues": batch},
            role=role,
        )
    print(f"Moved {len(keys_list)} issue(s) to sprint {target_id_int}: {', '.join(keys_list)}")
    return keys_list


TERMINAL_LANE_STATUSES = {
    "final review (human)",
    "erledigt",
    "done",
    "closed",
    "abgebrochen",
}

RESOLVED_BLOCKER_LINK_STATUSES = {
    "erledigt",
    "done",
    "closed",
    "abgebrochen",
}


def _is_human_assigned(issue, config=None):
    """Returns True when an issue is assigned to the human PO role/account."""
    fields = (issue or {}).get("fields") or {}
    assignee = fields.get("assignee")
    if not isinstance(assignee, dict) or not assignee:
        return False
    human_account_id = ju.get_account_id_for_role("human", config=config) or ju.ROLE_ACCOUNT_IDS.get("human")
    assignee_id = str(assignee.get("accountId") or "").strip()
    if human_account_id and assignee_id == str(human_account_id).strip():
        return True
    assignee_name = str(assignee.get("name") or "").strip().lower()
    assignee_display = str(assignee.get("displayName") or "").strip().lower()
    return assignee_name in ("human", "user", "rainer") or assignee_display in ("human", "rainer blind")


def _has_unresolved_blocks_link(issue, parent_key="", in_sprint_keys=None):
    """
    Returns True if `issue` has an unresolved blocking `issuelinks` dependency
    (inward `is blocked by` / `Blocks`, or reversed outward `is blocked by`)
    pointing to a non-Epic issue whose status is not in RESOLVED_BLOCKER_LINK_STATUSES.
    Blockers already present inside the same active sprint (`in_sprint_keys`) are treated
    as co-scheduled sprint work rather than external stalls (ATT-10536).
    """
    fields = (issue or {}).get("fields") or {}
    self_key = str((issue or {}).get("key") or "").strip().upper()
    parent_upper = str(parent_key or "").strip().upper()
    in_sprint_upper = {str(k).strip().upper() for k in (in_sprint_keys or ()) if str(k).strip()}
    for lk in (fields.get("issuelinks") or []):
        if not isinstance(lk, dict):
            continue
        link_type = lk.get("type") or {}
        type_name = str(link_type.get("name") or "").strip().lower()
        inward_label = str(link_type.get("inward") or "").strip().lower()
        outward_label = str(link_type.get("outward") or "").strip().lower()

        blocker_issue = None
        inward_issue = lk.get("inwardIssue")
        outward_issue = lk.get("outwardIssue")
        if isinstance(inward_issue, dict) and (
            inward_label == "is blocked by" or (type_name == "blocks" and inward_label != "blocks")
        ):
            blocker_issue = inward_issue
        elif isinstance(outward_issue, dict) and outward_label == "is blocked by":
            blocker_issue = outward_issue

        if not isinstance(blocker_issue, dict):
            continue
        blocker_key = str(blocker_issue.get("key") or "").strip().upper()
        if blocker_key and (
            blocker_key == self_key
            or (parent_upper and blocker_key == parent_upper)
            or blocker_key in in_sprint_upper
        ):
            continue
        blocker_fields = blocker_issue.get("fields") or {}
        blocker_itype = str((blocker_fields.get("issuetype") or {}).get("name") or "").strip().lower()
        if blocker_itype == "epic":
            continue
        blocker_status = str((blocker_fields.get("status") or {}).get("name") or "").strip().lower()
        if blocker_status not in RESOLVED_BLOCKER_LINK_STATUSES:
            return True
    return False


def _normalize_process_epic_set(process_epics=None):
    """Normalizes configurable process/governance/tooling Epic keys to an uppercase frozenset."""
    if process_epics is None:
        return ju.DEFAULT_PROCESS_GOVERNANCE_EPICS
    return frozenset(str(e).strip().upper() for e in process_epics if str(e).strip())


def get_active_sprint_lane_occupancy(
    target_sprint_id,
    role="coordinator",
    config=None,
    sprint_state_out=None,
    process_epics=None,
):
    """
    Inspects regular (non-Subtask, non-ceremony-retro) issues already in `target_sprint_id`
    via the Agile Sprint Issues endpoint (`/rest/agile/1.0/sprint/{id}/issue`) and returns
    `(active_epics, occupied_lanes)` for issues still occupying an execution lane.

    Terminal statuses (`TERMINAL_LANE_STATUSES`) are ignored for lane occupancy. Held
    non-terminal issues assigned to `human` or holding an unresolved `Blocks` link still add
    their Parent Epic to `active_epics` (preventing same-Epic merge collisions) while being
    excluded from `occupied_lanes` so autonomous Schichten are not starved (ATT-10560).

    When `sprint_state_out` (dict) is supplied, populates `active_barrier_keys` (non-terminal
    non-ceremony tickets carrying `pack-barrier`), `non_ceremony_keys` (all non-ceremony
    tickets in any status, including `Final Review (Human)` / `Erledigt`), and
    `active_process_lanes` / `active_process_epics` for the 1-of-3 process-lane cap (ATT-10666).
    """
    if config is None:
        config = ju.get_config(role=role)
    base = config["JIRA_URL"].rstrip("/")
    issues = ju.fetch_all_sprint_issues(
        base,
        int(target_sprint_id),
        "summary,status,issuetype,parent,labels,assignee,issuelinks",
        role=role,
    )
    effective_process_epics = _normalize_process_epic_set(process_epics)
    in_sprint_keys = {str(i.get("key") or "").strip().upper() for i in issues if isinstance(i, dict) and i.get("key")}
    active_epics = set()
    occupied_lanes = 0
    active_barrier_keys = []
    non_ceremony_keys = []
    active_process_epics = set()
    active_process_lanes = 0
    for issue in issues:
        fields = issue.get("fields") or {}
        itype = (fields.get("issuetype") or {}).get("name", "").lower()
        if itype in ("sub-task", "subtask"):
            continue
        occ_labels = [str(l).strip().lower() for l in (fields.get("labels") or [])]
        if ju.is_ceremony_retro_ticket(issue) or "weekly-retro" in occ_labels or "weekly-po-session" in occ_labels:
            continue
        issue_key = str(issue.get("key") or "?").strip().upper()
        non_ceremony_keys.append(issue_key)
        status_name = ((fields.get("status") or {}).get("name", "") or "").strip().lower()
        if status_name in TERMINAL_LANE_STATUSES:
            continue
        if "pack-barrier" in occ_labels:
            active_barrier_keys.append(issue_key)
        parent_obj = fields.get("parent") or {}
        epic_key = parent_obj.get("key") or f"__NO_EPIC__:{issue.get('key')}"
        active_epics.add(epic_key)
        if _is_human_assigned(issue, config=config) or _has_unresolved_blocks_link(
            issue, parent_key=parent_obj.get("key") or "", in_sprint_keys=in_sprint_keys
        ):
            continue
        occupied_lanes += 1
        if str(epic_key).strip().upper() in effective_process_epics:
            active_process_epics.add(str(epic_key).strip().upper())
            active_process_lanes += 1
    if isinstance(sprint_state_out, dict):
        sprint_state_out["active_barrier_keys"] = active_barrier_keys
        sprint_state_out["non_ceremony_keys"] = non_ceremony_keys
        sprint_state_out["active_process_epics"] = active_process_epics
        sprint_state_out["active_process_lanes"] = active_process_lanes
    return active_epics, occupied_lanes


RESOLVED_DEPENDENCY_STATUSES = {
    "final review (human)",
    "erledigt",
}

_DEP_HEADER_START_RE = re.compile(
    r"(?i)^(?:h[1-6]\.\s*|#+\s*|[*\-•+]\s*|\d+[.)]\s*|[*_`>\s])*?"
    r"(?:depends\s+on|dependenc(?:y|ies))\b(?:\s*[:\-–—*_`]*\s*(.*))?$"
)
_DEP_INLINE_RE = re.compile(
    r"(?i)(?:^|[\s*(•\-–—#*_>`\[])(?:depends\s+on|dependenc(?:y|ies))\b(.*)$"
)
_DEP_LIST_ITEM_RE = re.compile(r"^(?:\s*(?:[*+\-•]|\d+[.)])\s+|\s{2,})(.*)$")
_DEP_SECTION_HEADING_RE = re.compile(r"^(?:h[1-6]\.\s+|#+\s+)")
_DEP_KEY_RE = re.compile(r"\bATT-\d+\b", re.IGNORECASE)


def _extract_description_lines_for_dependencies(desc):
    """Extracts line-delimited text from plain strings or Jira ADF dicts (including inlineCard/link URLs)."""
    if not desc:
        return []
    if isinstance(desc, str):
        return desc.splitlines()
    if not isinstance(desc, dict):
        return str(desc).splitlines()

    lines = []
    current = []

    def _flush():
        lines.append("".join(current))
        current.clear()

    def _walk(node):
        if isinstance(node, dict):
            ntype = node.get("type")
            if ntype == "text":
                txt = str(node.get("text") or "")
                current.append(txt)
                for mark in (node.get("marks") or []):
                    if isinstance(mark, dict) and mark.get("type") == "link":
                        href = str((mark.get("attrs") or {}).get("href") or "")
                        if href and _DEP_KEY_RE.search(href) and not _DEP_KEY_RE.search(txt):
                            current.append(f" ({href})")
                return
            if ntype in ("inlineCard", "blockCard"):
                url = str((node.get("attrs") or {}).get("url") or "")
                if url:
                    current.append(url)
                if ntype == "blockCard":
                    _flush()
                return
            if ntype == "hardBreak":
                _flush()
                return
            if ntype == "listItem":
                if not current:
                    current.append("- ")
                for child in (node.get("content") or []):
                    _walk(child)
                if current:
                    _flush()
                return
            if ntype in ("paragraph", "heading", "blockquote", "codeBlock", "tableRow"):
                for child in (node.get("content") or []):
                    _walk(child)
                _flush()
                return
            if "content" in node and isinstance(node["content"], list):
                for child in node["content"]:
                    _walk(child)
            else:
                for val in node.values():
                    _walk(val)
        elif isinstance(node, list):
            for item in node:
                _walk(item)

    _walk(desc)
    if current:
        _flush()
    return lines


def extract_upstream_dependencies(issue):
    """
    Extracts upstream blocking dependency ticket keys from Jira `issuelinks`
    (Blocks where `inwardIssue` blocks this candidate, i.e. `is blocked by`)
    and explicit `Depends on` / `Dependencies:` declarations in `description`.

    Returns `(dep_keys, inline_statuses)` where `dep_keys` is a deduplicated
    order-preserving list of uppercase `ATT-<N>` keys excluding self-references,
    and `inline_statuses` maps any `inwardIssue` key whose status was embedded in
    `issuelinks` to its status string.
    """
    self_key = str((issue or {}).get("key") or "").strip().upper()
    fields = (issue or {}).get("fields") or {}
    itype = str((fields.get("issuetype") or {}).get("name") or "").strip().lower()
    parent_key = ""
    if itype not in ("sub-task", "subtask"):
        parent_key = str((fields.get("parent") or {}).get("key") or "").strip().upper()
    dep_keys = []
    seen = set()
    inline_statuses = {}

    def _add_dep(raw_key):
        k = str(raw_key or "").strip().upper()
        if not k or k == self_key or (parent_key and k == parent_key):
            return
        if k not in seen:
            seen.add(k)
            dep_keys.append(k)

    for lk in (fields.get("issuelinks") or []):
        if not isinstance(lk, dict):
            continue
        link_type = lk.get("type") or {}
        type_name = str(link_type.get("name") or "").strip().lower()
        inward_label = str(link_type.get("inward") or "").strip().lower()
        inward_issue = lk.get("inwardIssue")
        if isinstance(inward_issue, dict) and (inward_label == "is blocked by" or type_name == "blocks"):
            up_key = str(inward_issue.get("key") or "").strip().upper()
            up_itype = str(((inward_issue.get("fields") or {}).get("issuetype") or {}).get("name") or "").strip().lower()
            if up_itype == "epic":
                continue
            if up_key and up_key != self_key and up_key != parent_key:
                _add_dep(up_key)
                up_status = (((inward_issue.get("fields") or {}).get("status") or {}).get("name") or "").strip()
                if up_status and up_key not in inline_statuses:
                    inline_statuses[up_key] = up_status

    lines = _extract_description_lines_for_dependencies(fields.get("description"))
    in_dep_list = False
    allow_leading_blank = False
    for raw_line in lines:
        stripped = raw_line.strip()
        if not stripped:
            if in_dep_list and allow_leading_blank:
                continue
            in_dep_list = False
            allow_leading_blank = False
            continue

        header_match = _DEP_HEADER_START_RE.match(stripped)
        if header_match:
            tail = (header_match.group(1) or "").strip()
            for m in _DEP_KEY_RE.findall(tail):
                _add_dep(m)
            in_dep_list = True
            allow_leading_blank = (tail == "")
            continue

        if in_dep_list:
            if _DEP_SECTION_HEADING_RE.match(stripped):
                in_dep_list = False
                allow_leading_blank = False
            else:
                list_match = _DEP_LIST_ITEM_RE.match(raw_line)
                if list_match:
                    for m in _DEP_KEY_RE.findall(list_match.group(1)):
                        _add_dep(m)
                    allow_leading_blank = False
                    continue
                if re.match(r"^(?:\[)?ATT-\d+\b", stripped, re.IGNORECASE):
                    for m in _DEP_KEY_RE.findall(stripped):
                        _add_dep(m)
                    allow_leading_blank = False
                    continue
                in_dep_list = False
                allow_leading_blank = False

        inline_match = _DEP_INLINE_RE.search(stripped)
        if inline_match:
            for m in _DEP_KEY_RE.findall(inline_match.group(1)):
                _add_dep(m)

    return dep_keys, inline_statuses


def _check_candidate_upstream_blockers(issue, known_statuses, status_resolver=None, known_epic_keys=None):
    """
    Returns list of `(upstream_key, status_name)` tuples for any unresolved upstream
    dependencies blocking `issue`. Only `Final Review (Human)` and `Erledigt` are
    considered resolved; all other statuses (or missing/unknown) block the candidate.
    Epics (`issuetype == Epic`, including the candidate's own parent Epic) are excluded.
    """
    dep_keys, inline_statuses = extract_upstream_dependencies(issue)
    if not dep_keys:
        return []
    epic_keys = known_epic_keys if known_epic_keys is not None else set()
    fields = (issue or {}).get("fields") or {}
    itype = str((fields.get("issuetype") or {}).get("name") or "").strip().lower()
    if itype not in ("sub-task", "subtask"):
        parent_key = str((fields.get("parent") or {}).get("key") or "").strip().upper()
        if parent_key:
            epic_keys.add(parent_key)

    blockers = []
    for dep_key in dep_keys:
        if dep_key in epic_keys:
            continue
        status_name = known_statuses.get(dep_key)
        if not status_name:
            status_name = inline_statuses.get(dep_key)
            if status_name:
                known_statuses[dep_key] = status_name
        if not status_name and status_resolver is not None:
            resolved = status_resolver(dep_key)
            dep_itype = ""
            if isinstance(resolved, dict):
                dep_itype = str(resolved.get("issuetype") or "").strip().lower()
                status_name = str(resolved.get("status") or "").strip() or "UNKNOWN"
            elif isinstance(resolved, tuple) and len(resolved) >= 2:
                status_name = str(resolved[0] or "").strip() or "UNKNOWN"
                dep_itype = str(resolved[1] or "").strip().lower()
            else:
                status_name = str(resolved).strip() if resolved else "UNKNOWN"
            if dep_itype == "epic":
                epic_keys.add(dep_key)
                continue
            known_statuses[dep_key] = status_name
        if not status_name:
            status_name = "UNKNOWN"
        if status_name.strip().lower() not in RESOLVED_DEPENDENCY_STATUSES:
            blockers.append((dep_key, status_name))
    return blockers


def select_greedy_bin_pack_tickets(
    ranked_issues,
    max_lanes=3,
    max_sp_per_lane=None,
    require_tier=False,
    active_epics=None,
    occupied_lanes=None,
    upstream_statuses=None,
    status_resolver=None,
    sprint_has_non_ceremony=None,
    process_epics=None,
    max_process_lanes=DEFAULT_MAX_PROCESS_LANES,
    active_process_lanes=None,
):
    """
    Multi-Lane Just-in-Time (JIT) Disjoint-Epic Pull & Legacy Bin-Packing (ATT-8030, ATT-8162, REQ-PRO-097.2, ATT-9540, ATT-10666):
    Iterates ranked issues in strict ORDER BY rank ASC (never top[:X]) and selects eligible
    `Zu erledigen` tickets across disjoint Parent Epics.

    - **Default JIT mode (`max_sp_per_lane=None`)**: Pulls strictly **1 ticket per free lane**
      across disjoint Epics, automatically excluding any `active_epics` already in-flight in the
      target sprint and capping total active lanes (`occupied_lanes + len(newly_opened_lanes) <= max_lanes`).
      This guarantees strict PO rank order (`ORDER BY rank ASC`) across all Epics so lower-ranked
      follow-up tickets never leapfrog higher-ranked tickets from a 4th+ Epic.
    - **1-of-3 Process-Lane Capacity Cap (`ATT-10666`)**: At most `max_process_lanes` (default `1`)
      parallel lane may simultaneously hold a ticket from `process_epics` (default
      `DEFAULT_PROCESS_GOVERNANCE_EPICS`) whenever eligible Android product Epic tickets exist in
      `Vom PO Freigegeben` (`447`), reserving `>= 2` lanes for product Epics. Excess process-epic
      candidates encountered before any `pack-barrier` are deferred and used strictly as an explicit
      logged fallback when zero eligible product tickets remain to fill open lanes.
    - **Optional legacy batch mode (`max_sp_per_lane=<float>`)**: Accumulates multiple tickets per
      opened Epic lane up to `max_sp_per_lane`.

    If `require_tier=True` (enforced by `pack_sprint_from_po_queue`), any eligible candidate lacking a
    canonical `tier-a`/`tier-b`/`tier-c` label causes refusal with an actionable classification prompt.

    Issues without an explicit Parent Epic use their own key as a synthetic lane group so unrelated
    standalone items never collide with named Epics.
    """
    if require_tier:
        unlabeled = []
        for issue in ranked_issues:
            fields = issue.get("fields", {})
            itype = fields.get("issuetype", {}).get("name", "").lower()
            if itype in ("sub-task", "subtask"):
                continue
            labels = [str(l).strip().lower() for l in (fields.get("labels") or [])]
            if ju.is_ceremony_retro_ticket(issue) or "weekly-retro" in labels or "weekly-po-session" in labels:
                continue
            if (fields.get("status", {}).get("name", "") or "").strip().lower() != "zu erledigen":
                continue
            if "human-execution" in labels:
                continue
            raw_sp = fields.get(ju.STORY_POINTS_FIELD)
            try:
                issue_sp = float(raw_sp) if raw_sp is not None else 3.0
            except (ValueError, TypeError):
                issue_sp = 3.0
            if issue_sp > float(ju.PO_DECISION_ANALYSIS_SP):
                continue
            if ju.get_issue_risk_tier(fields) is None:
                unlabeled.append(issue.get("key", "?"))
        if unlabeled:
            print(
                f"ERROR: Refusing to pack sprint — {len(unlabeled)} eligible ticket(s) in '{ju.PO_RELEASED_QUEUE_NAME}' "
                f"lack a mandatory risk tier ({ju.RISK_TIER_FIELD_ID} or tier-a / tier-b / tier-c label) per ATT-9540:\n"
                f"  Unclassified: {', '.join(unlabeled)}\n"
                f"Classify each ticket first via: python3 tools/jira_util.py --as coordinator set-tier <KEY> <tier-a|tier-b|tier-c>",
                file=sys.stderr,
            )
            sys.exit(1)

    excluded_epics = {str(e).strip() for e in (active_epics or []) if e}
    used_lanes = int(occupied_lanes) if occupied_lanes is not None else len(excluded_epics)
    available_lanes = max(0, int(max_lanes) - used_lanes)
    if available_lanes == 0:
        return []

    effective_process_epics = _normalize_process_epic_set(process_epics)
    if active_process_lanes is not None:
        used_process_lanes = int(active_process_lanes)
    else:
        used_process_lanes = sum(
            1 for e in excluded_epics if str(e).strip().upper() in effective_process_epics
        )
    process_cap = int(max_process_lanes) if max_process_lanes is not None else None

    known_statuses = {}
    known_epic_keys = set()
    for issue in ranked_issues:
        k = str((issue or {}).get("key") or "").strip().upper()
        f = (issue or {}).get("fields") or {}
        st = ((f.get("status") or {}).get("name") or "").strip()
        it = ((f.get("issuetype") or {}).get("name") or "").strip().lower()
        if k and st:
            known_statuses[k] = st
        if k and it == "epic":
            known_epic_keys.add(k)
    if upstream_statuses:
        for k, st in upstream_statuses.items():
            if k and st:
                known_statuses[str(k).strip().upper()] = str(st).strip()

    selected = []
    lane_epics = []
    lane_sp = {}
    selected_process_epics = set()
    deferred_process_candidates = []
    has_non_ceremony_in_sprint = (
        bool(sprint_has_non_ceremony)
        if sprint_has_non_ceremony is not None
        else (bool(excluded_epics) or (used_lanes > 0))
    )
    seen_eligible_above = False

    for issue in ranked_issues:
        fields = issue.get("fields", {})
        itype = fields.get("issuetype", {}).get("name", "").lower()
        if itype in ("sub-task", "subtask"):
            continue
        labels = [str(l).strip().lower() for l in (fields.get("labels") or [])]
        if ju.is_ceremony_retro_ticket(issue) or "weekly-retro" in labels or "weekly-po-session" in labels:
            continue
        status_name = fields.get("status", {}).get("name", "").strip().lower()
        if status_name != "zu erledigen":
            continue
        if "human-execution" in labels:
            continue

        parent_obj = fields.get("parent") or {}
        epic_key = parent_obj.get("key") or f"__NO_EPIC__:{issue.get('key')}"
        is_process_epic = str(epic_key).strip().upper() in effective_process_epics

        # Story Points extraction (default 3.0 SP per ATT-8162); skip oversized > 8 SP (13/21 SP) tickets requiring mandatory split
        raw_sp = fields.get(ju.STORY_POINTS_FIELD)
        try:
            issue_sp = float(raw_sp) if raw_sp is not None else 3.0
        except (ValueError, TypeError):
            issue_sp = 3.0
        if issue_sp > float(ju.PO_DECISION_ANALYSIS_SP):
            continue

        candidate_key = str(issue.get("key") or "?").strip().upper()
        if "pack-barrier" in labels:
            if seen_eligible_above or has_non_ceremony_in_sprint:
                reasons = []
                if seen_eligible_above:
                    reasons.append("higher-ranked eligible ticket(s) still exist in Vom PO Freigegeben")
                if has_non_ceremony_in_sprint:
                    reasons.append("target sprint still contains non-ceremony ticket(s)")
                print(
                    f"Stopping at pack-barrier {candidate_key}: cannot cut yet because "
                    f"{' and '.join(reasons)}. Halting before barrier and lower-ranked tickets."
                )
                break
            blockers = _check_candidate_upstream_blockers(
                issue,
                known_statuses,
                status_resolver=status_resolver,
                known_epic_keys=known_epic_keys,
            )
            if blockers:
                for dep_key, dep_status in blockers:
                    print(f"Skipping {candidate_key}: blocked by unresolved upstream dependency {dep_key} ({dep_status})")
                print(
                    f"Stopping at pack-barrier {candidate_key}: barrier ticket has unresolved upstream blocker(s). "
                    f"Halting before lower-ranked tickets."
                )
                break
            if epic_key in excluded_epics:
                print(
                    f"Stopping at pack-barrier {candidate_key}: parent Epic {epic_key} is already active. "
                    f"Halting before lower-ranked tickets."
                )
                break
            if len(lane_epics) < available_lanes:
                lane_epics.append(epic_key)
                lane_sp[epic_key] = issue_sp
                selected.append(issue)
                if is_process_epic:
                    selected_process_epics.add(str(epic_key).strip().upper())
                print(
                    f"Pack-barrier {candidate_key}: clean cut boundary reached "
                    f"(0 eligible tickets above barrier in queue, 0 non-ceremony tickets in target sprint); "
                    f"pulling ONLY {candidate_key} and halting before lower-ranked tickets."
                )
            break

        # Any eligible non-ceremony 'Zu erledigen' ticket above a lower-ranked pack-barrier acts as a fence
        # even if skipped below due to Epic collision or upstream dependency (ATT-10901).
        seen_eligible_above = True

        if epic_key in excluded_epics:
            # Another lane is already executing this Epic right now; skip to prevent merge collision.
            continue

        blockers = _check_candidate_upstream_blockers(
            issue,
            known_statuses,
            status_resolver=status_resolver,
            known_epic_keys=known_epic_keys,
        )
        if blockers:
            for dep_key, dep_status in blockers:
                print(f"Skipping {candidate_key}: blocked by unresolved upstream dependency {dep_key} ({dep_status})")
            continue

        if epic_key in lane_sp:
            # Epic is already assigned to a newly opened lane in this call
            if max_sp_per_lane is not None:
                if lane_sp[epic_key] + issue_sp <= max_sp_per_lane:
                    lane_sp[epic_key] += issue_sp
                    selected.append(issue)
                # Excess tickets exceeding max_sp_per_lane remain in Vom PO Freigegeben
        elif any(d_epic == epic_key for _, d_epic, _ in deferred_process_candidates):
            # Same-Epic legacy batch accumulation for an already-deferred process Epic
            if max_sp_per_lane is not None:
                deferred_process_candidates.append((issue, epic_key, issue_sp))
        else:
            # Epic not yet assigned; check 1-of-3 process-lane cap before opening a free lane
            if (
                is_process_epic
                and process_cap is not None
                and (used_process_lanes + len(selected_process_epics)) >= process_cap
            ):
                deferred_process_candidates.append((issue, epic_key, issue_sp))
                print(
                    f"Process-lane cap ({process_cap}/{max_lanes}): deferring {candidate_key} "
                    f"(Epic {epic_key}) to reserve capacity for Android product Epics."
                )
                continue
            if len(lane_epics) < available_lanes:
                lane_epics.append(epic_key)
                lane_sp[epic_key] = issue_sp
                selected.append(issue)
                if is_process_epic:
                    selected_process_epics.add(str(epic_key).strip().upper())
                if max_sp_per_lane is None and len(lane_epics) >= available_lanes:
                    break

    # Explicit fallback when zero eligible product tickets remained to fill remaining open lanes (ATT-10666)
    if len(lane_epics) < available_lanes and deferred_process_candidates:
        fallback_keys = []
        for issue, epic_key, issue_sp in deferred_process_candidates:
            c_key = str(issue.get("key") or "?").strip().upper()
            if epic_key in lane_sp:
                if max_sp_per_lane is not None and lane_sp[epic_key] + issue_sp <= max_sp_per_lane:
                    lane_sp[epic_key] += issue_sp
                    selected.append(issue)
                    fallback_keys.append(c_key)
                continue
            if len(lane_epics) >= available_lanes:
                break
            lane_epics.append(epic_key)
            lane_sp[epic_key] = issue_sp
            selected.append(issue)
            fallback_keys.append(c_key)
        if fallback_keys:
            print(
                f"Process-lane cap fallback: 0 eligible product tickets remain in '{ju.PO_RELEASED_QUEUE_NAME}' "
                f"(ID {ju.PO_RELEASED_QUEUE_SPRINT_ID}); filling {len(fallback_keys)} open lane(s) with "
                f"process ticket(s): {', '.join(fallback_keys)}."
            )

    return selected


def pack_sprint_from_po_queue(
    target_sprint_id,
    max_lanes=3,
    max_sp_per_lane=None,
    role="coordinator",
    require_tier=True,
    process_epics=None,
    max_process_lanes=DEFAULT_MAX_PROCESS_LANES,
):
    """
    Pulls PO-approved tickets out of 'Vom PO Freigegeben' (ID 447) into target sprint.
    In default JIT mode (`max_sp_per_lane=None`), inspects in-flight tickets in `target_sprint_id`
    and pulls strictly 1 highest-ranked disjoint-Epic ticket per free lane, enforcing the 1-of-3
    process-lane capacity cap across `process_epics` whenever eligible product tickets exist (ATT-10666).
    """
    if role != "coordinator":
        print("Error: pack-sprint is restricted to '--as coordinator'.", file=sys.stderr)
        sys.exit(1)
    if int(target_sprint_id) in ju.PROTECTED_PSEUDO_SPRINT_IDS:
        print(f"Error: Target sprint cannot be a protected pseudo-sprint (ID {target_sprint_id}).", file=sys.stderr)
        sys.exit(1)
    config = ju.get_config(role=role)
    active_epics = set()
    occupied_lanes = 0
    sprint_state = {}
    has_non_ceremony_in_sprint = False
    active_process_lanes = None
    if max_sp_per_lane is None:
        try:
            active_epics, occupied_lanes = ju.get_active_sprint_lane_occupancy(
                target_sprint_id,
                role=role,
                config=config,
                sprint_state_out=sprint_state,
                process_epics=process_epics,
            )
        except TypeError:
            active_epics, occupied_lanes = ju.get_active_sprint_lane_occupancy(
                target_sprint_id, role=role, config=config, sprint_state_out=sprint_state
            )
        if "active_process_lanes" in sprint_state:
            active_process_lanes = int(sprint_state.get("active_process_lanes") or 0)
        active_barrier_keys = sprint_state.get("active_barrier_keys") or []
        if active_barrier_keys:
            print(
                f"Pack-barrier lock active in sprint {target_sprint_id}: active non-terminal barrier ticket(s) "
                f"{', '.join(active_barrier_keys)} must complete or leave the sprint before pulling new tickets."
            )
            return []
        has_non_ceremony_in_sprint = (
            bool(sprint_state.get("non_ceremony_keys")) or bool(active_epics) or (occupied_lanes > 0)
        )
        if occupied_lanes >= int(max_lanes):
            epics_desc = ", ".join(sorted(active_epics)) if active_epics else "none"
            print(
                f"All {max_lanes} lane(s) in sprint {target_sprint_id} are already occupied "
                f"({occupied_lanes} active; Epics: {epics_desc}). No tickets pulled."
            )
            return []
    jql = f"project = ATT AND sprint = {ju.PO_RELEASED_QUEUE_SPRINT_ID} AND issuetype != Sub-task ORDER BY rank ASC"
    ranked = ju.paged_jql_search(
        jql,
        ["summary", "status", "issuetype", "parent", "labels", "issuelinks", "description", ju.STORY_POINTS_FIELD, ju.RISK_TIER_FIELD_ID],
        role=role,
        config=config,
    )
    base_url = (config.get("JIRA_URL") or "").rstrip("/")

    def _resolve_upstream_status(dep_key):
        if not base_url:
            return {"status": "UNKNOWN", "issuetype": ""}
        try:
            data = ju.jira_request(f"{base_url}/rest/api/2/issue/{dep_key}?fields=status,issuetype", role=role)
            fields_obj = (data or {}).get("fields") or {}
            st = (fields_obj.get("status") or {}).get("name")
            itype_name = (fields_obj.get("issuetype") or {}).get("name")
            return {
                "status": str(st).strip() if st else "UNKNOWN",
                "issuetype": str(itype_name).strip() if itype_name else "",
            }
        except Exception:
            return {"status": "UNKNOWN", "issuetype": ""}

    chosen = select_greedy_bin_pack_tickets(
        ranked,
        max_lanes=max_lanes,
        max_sp_per_lane=max_sp_per_lane,
        require_tier=require_tier,
        active_epics=active_epics if max_sp_per_lane is None else None,
        occupied_lanes=occupied_lanes if max_sp_per_lane is None else None,
        status_resolver=_resolve_upstream_status,
        sprint_has_non_ceremony=has_non_ceremony_in_sprint if max_sp_per_lane is None else False,
        process_epics=process_epics,
        max_process_lanes=max_process_lanes,
        active_process_lanes=active_process_lanes if max_sp_per_lane is None else None,
    )
    keys = [c["key"] for c in chosen]
    if not keys:
        if active_epics:
            print(
                f"No eligible disjoint-Epic 'Zu erledigen' tickets found in '{ju.PO_RELEASED_QUEUE_NAME}' "
                f"(ID {ju.PO_RELEASED_QUEUE_SPRINT_ID}; excluded active Epics: {', '.join(sorted(active_epics))})."
            )
        else:
            print(f"No eligible 'Zu erledigen' tickets found in '{ju.PO_RELEASED_QUEUE_NAME}' (ID {ju.PO_RELEASED_QUEUE_SPRINT_ID}).")
        return []
    tier_counts = {"tier-a": 0, "tier-b": 0, "tier-c": 0, "unclassified": 0}
    total_sp = 0.0
    for c in chosen:
        t = ju.get_issue_risk_tier(c) or "unclassified"
        tier_counts[t] += 1
        sp_raw = (c.get("fields") or {}).get(ju.STORY_POINTS_FIELD)
        total_sp += float(sp_raw) if sp_raw is not None else 3.0
    if max_sp_per_lane is None:
        epics_desc = ", ".join(sorted(active_epics)) if active_epics else "none"
        print(
            f"JIT Pull: filling {len(keys)} free lane(s) (occupied={occupied_lanes}/{max_lanes}, "
            f"excluded active Epics={epics_desc})."
        )
    print(
        f"Packed Tier Mix: tier-a={tier_counts['tier-a']}, tier-b={tier_counts['tier-b']}, "
        f"tier-c={tier_counts['tier-c']} (total {len(keys)} tickets, {total_sp:g} SP)."
    )
    ju.move_issues_to_sprint_guarded(int(target_sprint_id), keys, role=role, source_sprint_id=ju.PO_RELEASED_QUEUE_SPRINT_ID)
    return keys


def route_to_po_action_queue(issue_key, role="coordinator"):
    """
    Routes a non-field-test ticket requiring human PO action (PO decisions, Play Console/OAuth
    prerequisites, interactive-PO audit tasks) into 'Bereit für PO Abnahme' (ID 453), applies the
    'human-execution' label so AI lanes never pull it, and assigns it to 'human' (Rule 3.1).
    """
    if role != "coordinator":
        print("Error: route-po-action is restricted to '--as coordinator'.", file=sys.stderr)
        sys.exit(1)
    ju.add_label(issue_key, ["human-execution"], role=role)
    ju.assign_issue(issue_key, "human", role=role)
    ju.move_issues_to_sprint_guarded(ju.PO_REVIEW_QUEUE_SPRINT_ID, [issue_key], role=role)
    print(f"Moved {issue_key} to '{ju.PO_REVIEW_QUEUE_NAME}' (ID {ju.PO_REVIEW_QUEUE_SPRINT_ID}) with label 'human-execution'.")
    return True


def defer_to_systemtest_queue(issue_key, role="coordinator"):
    """
    Moves an outdoor/hardware field-test ticket (SYS.5 / Deferred Field Test) into
    'Bereit für PO Systemtest' (ID 454), applies the 'human-execution' label, and assigns it
    to 'human' (Rule 7.6).
    """
    if role != "coordinator":
        print("Error: defer-systemtest is restricted to '--as coordinator'.", file=sys.stderr)
        sys.exit(1)
    ju.add_label(issue_key, ["human-execution"], role=role)
    ju.assign_issue(issue_key, "human", role=role)
    ju.move_issues_to_sprint_guarded(ju.PO_SYSTEMTEST_QUEUE_SPRINT_ID, [issue_key], role=role)
    print(f"Moved {issue_key} to '{ju.PO_SYSTEMTEST_QUEUE_NAME}' (ID {ju.PO_SYSTEMTEST_QUEUE_SPRINT_ID}) with label 'human-execution'.")
    return True


def return_unstarted_to_po_queue(sprint_arg=None, role="coordinator"):
    """
    03:25 / 15:25 Start-Cutoff handler (ATT-8030):
    Moves untouched 'Zu erledigen' regular tickets from the closing sprint cleanly back to the top of
    'Vom PO Freigegeben' (ID 447) ahead of lower queued items.
    """
    if role != "coordinator":
        print("Error: return-unstarted is restricted to '--as coordinator'.", file=sys.stderr)
        sys.exit(1)
    config = ju.get_config(role=role)
    base = config['JIRA_URL'].rstrip('/')
    boards = ju.jira_request(f"{base}/rest/agile/1.0/board", role=role).get("values", [])
    if not boards:
        print("Error: No Agile board found.", file=sys.stderr)
        sys.exit(1)
    board_id = boards[0]["id"]
    target_sprint = ju.resolve_sprint_object(base, board_id, sprint_arg=sprint_arg, role=role)
    if not target_sprint:
        print("Error: Source sprint not found.", file=sys.stderr)
        sys.exit(1)
    s_id = int(target_sprint["id"])
    if s_id in ju.PROTECTED_PSEUDO_SPRINT_IDS:
        print(f"Error: Source sprint cannot be protected pseudo-sprint '{target_sprint.get('name')}' (ID {s_id}).", file=sys.stderr)
        sys.exit(1)
    issues = ju.fetch_all_sprint_issues(base, s_id, "summary,status,issuetype", role=role)
    untouched = []
    for issue in issues:
        fields = issue.get("fields", {})
        if fields.get("issuetype", {}).get("subtask", False):
            continue
        if ju.is_ceremony_retro_ticket(issue):
            continue
        status_name = fields.get("status", {}).get("name", "").strip().lower()
        if status_name == "zu erledigen":
            untouched.append(issue["key"])
    if not untouched:
        print(f"No untouched 'Zu erledigen' regular tickets to return from sprint '{target_sprint.get('name')}' (ID {s_id}).")
        return []
    # Find current top-ranked item in 447 so returned items stay ahead of queued items
    existing_po = ju.paged_jql_search(
        f"project = ATT AND sprint = {ju.PO_RELEASED_QUEUE_SPRINT_ID} AND issuetype != Sub-task ORDER BY rank ASC",
        ["summary"],
        role=role,
        config=config,
    )
    top_po_key = next((item["key"] for item in existing_po if item.get("key") not in untouched), None)
    ju.move_issues_to_sprint_guarded(
        ju.PO_RELEASED_QUEUE_SPRINT_ID,
        untouched,
        role=role,
        cutoff_return=True,
        source_sprint_id=s_id,
    )
    if top_po_key:
        try:
            ju.jira_request(
                f"{base}/rest/agile/1.0/issue/rank",
                method="PUT",
                payload={"issues": untouched, "rankBeforeIssue": top_po_key},
                role=role,
            )
            print(f"Ranked returned tickets before {top_po_key} at top of '{ju.PO_RELEASED_QUEUE_NAME}'.")
        except Exception as e:
            print(f"Warning: Could not rank returned tickets before {top_po_key}: {e}", file=sys.stderr)
    return untouched


def swap_future_sprint_keep_po_queue_last(new_future_sprint_id, role="coordinator"):
    """
    Keeps permanent pseudo-sprint 'Vom PO Freigegeben' (ID 447) positioned right above Product Backlog
    by calling /rest/agile/1.0/sprint/{sprintId}/swap with sprintToSwapWith=447 (SUP.10.BP4 / ATT-8030).
    """
    if role != "coordinator":
        print("Error: swap-po-queue is restricted to '--as coordinator'.", file=sys.stderr)
        sys.exit(1)
    new_id_int = int(new_future_sprint_id)
    if new_id_int in ju.PROTECTED_PSEUDO_SPRINT_IDS:
        print(f"Error: Cannot swap protected pseudo-sprint (ID {new_id_int}).", file=sys.stderr)
        sys.exit(1)
    config = ju.get_config(role=role)
    base = config['JIRA_URL'].rstrip('/')
    ju.jira_request(
        f"{base}/rest/agile/1.0/sprint/{new_id_int}/swap",
        method="POST",
        payload={"sprintToSwapWith": ju.PO_RELEASED_QUEUE_SPRINT_ID},
        role=role,
    )
    print(f"Swapped future sprint {new_id_int} above '{ju.PO_RELEASED_QUEUE_NAME}' (ID {ju.PO_RELEASED_QUEUE_SPRINT_ID}).")
    return True


def _wait_for_sprint_issues_visible(
    base,
    sprint_id,
    expected_keys,
    role="coordinator",
    max_attempts=6,
    poll_interval=1.0,
):
    """
    Waits briefly after moving issues into `sprint_id` until `/rest/agile/1.0/sprint/{id}/issue`
    reflects all `expected_keys`, avoiding transient Jira Cloud index lag when `pack-sprint`
    runs immediately after `carryover-wip` (ATT-10297).
    """
    expected = {str(k).strip().upper() for k in (expected_keys or []) if k}
    if not expected:
        return True
    for attempt in range(max_attempts):
        try:
            visible_issues = ju.fetch_all_sprint_issues(base, int(sprint_id), "summary", role=role)
            visible_keys = {
                str(item.get("key") or "").strip().upper()
                for item in (visible_issues or [])
                if isinstance(item, dict)
            }
            if expected.issubset(visible_keys):
                return True
        except Exception as _exc:
            _log_swallowed_exception("sprint_packing._wait_for_sprint_issues_visible:1042", _exc)
        if attempt + 1 < max_attempts:
            time.sleep(poll_interval)
    return False


def carryover_wip_to_sprint(from_sprint_arg, to_sprint_arg, role="coordinator"):
    """
    Continuous Schicht Rollover (Rule 2.2):
    Moves in-flight WIP tickets (status not in {'Zu erledigen', 'Final Review (Human)', 'Erledigt'}
    and excluding 'Review & Retro') from the closing Schicht directly into the target Schicht sprint
    without interrupting active worktrees.
    """
    if role != "coordinator":
        print("Error: carryover-wip is restricted to '--as coordinator'.", file=sys.stderr)
        sys.exit(1)
    config = ju.get_config(role=role)
    base = config['JIRA_URL'].rstrip('/')
    boards = ju.jira_request(f"{base}/rest/agile/1.0/board", role=role).get("values", [])
    if not boards:
        print("Error: No Agile board found.", file=sys.stderr)
        sys.exit(1)
    board_id = boards[0]["id"]
    src_sprint = ju.resolve_sprint_object(base, board_id, sprint_arg=from_sprint_arg, role=role)
    dst_sprint = ju.resolve_sprint_object(base, board_id, sprint_arg=to_sprint_arg, role=role)
    if not src_sprint or not dst_sprint:
        print("Error: Source or target sprint not found.", file=sys.stderr)
        sys.exit(1)
    src_id = int(src_sprint["id"])
    dst_id = int(dst_sprint["id"])
    if src_id in ju.PROTECTED_PSEUDO_SPRINT_IDS or dst_id in ju.PROTECTED_PSEUDO_SPRINT_IDS:
        print("Error: carryover-wip cannot use protected pseudo-sprints.", file=sys.stderr)
        sys.exit(1)
    issues = ju.fetch_all_sprint_issues(base, src_id, "summary,status,issuetype", role=role)
    wip_keys = []
    terminal_or_todo = {"zu erledigen", "final review (human)", "erledigt"}
    for issue in issues:
        fields = issue.get("fields", {})
        if fields.get("issuetype", {}).get("subtask", False):
            continue
        if ju.is_ceremony_retro_ticket(issue):
            continue
        status_name = fields.get("status", {}).get("name", "").strip().lower()
        if status_name not in terminal_or_todo:
            wip_keys.append(issue["key"])
    if not wip_keys:
        print(f"No in-flight WIP tickets to carry over from sprint '{src_sprint.get('name')}' (ID {src_id}).")
        return []
    moved = ju.move_issues_to_sprint_guarded(dst_id, wip_keys, role=role, source_sprint_id=src_id, wip_carryover=True)
    _wait_for_sprint_issues_visible(base, dst_id, moved, role=role)
    return moved


def archive_po_acceptance(sprint_arg=None, role="coordinator"):
    """
    Post-close PO Acceptance Staging (Rule 9.1 / ATT-9728):
    Moves completed 'Final Review (Human)' product tickets (excluding 'human-execution' and
    per-Schicht 'Review & Retro' ceremony tickets, while preserving weekly 'Wochen Review & Retro')
    from a sprint into protected pseudo-sprint 'Bereit für PO Abnahme' (ID 453) so Backlog
    and 'Vom PO Freigegeben' remain uncluttered.
    """
    if role != "coordinator":
        print("Error: archive-po-acceptance is restricted to '--as coordinator'.", file=sys.stderr)
        sys.exit(1)
    config = ju.get_config(role=role)
    base = config['JIRA_URL'].rstrip('/')
    boards = ju.jira_request(f"{base}/rest/agile/1.0/board", role=role).get("values", [])
    if not boards:
        print("Error: No Agile board found.", file=sys.stderr)
        sys.exit(1)
    board_id = boards[0]["id"]
    src_sprint = ju.resolve_sprint_object(base, board_id, sprint_arg=sprint_arg, role=role)
    if not src_sprint:
        print("Error: Source sprint not found.", file=sys.stderr)
        sys.exit(1)
    src_id = int(src_sprint["id"])
    if src_id in ju.PROTECTED_PSEUDO_SPRINT_IDS:
        print(f"Error: Source sprint cannot be protected pseudo-sprint ID {src_id}.", file=sys.stderr)
        sys.exit(1)
    issues = ju.fetch_all_sprint_issues(base, src_id, "summary,status,issuetype,labels", role=role)
    ready_keys = []
    for issue in issues:
        fields = issue.get("fields", {})
        if fields.get("issuetype", {}).get("subtask", False):
            continue
        labels = [str(l).strip().lower() for l in (fields.get("labels") or [])]
        if ju.is_per_schicht_retro_ceremony_ticket(issue):
            continue
        status_name = fields.get("status", {}).get("name", "").strip().lower()
        if status_name == "final review (human)" and "human-execution" not in labels:
            ready_keys.append(issue["key"])
    if not ready_keys:
        print(f"No 'Final Review (Human)' tickets to move into '{ju.PO_REVIEW_QUEUE_NAME}' (ID {ju.PO_REVIEW_QUEUE_SPRINT_ID}).")
        return []
    return ju.move_issues_to_sprint_guarded(ju.PO_REVIEW_QUEUE_SPRINT_ID, ready_keys, role=role, source_sprint_id=src_id)


_SCHICHT_DATE_RE = re.compile(r"(?<!\d)(20\d{2})-(\d{2})-(\d{2})(?!\d)")
