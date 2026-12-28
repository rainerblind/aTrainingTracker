"""Modularized Jira subsystem `stage_transitions` behind `tools/jira_util.py`."""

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

STAGE_ALIASES = {
    "1": "1", "stage1": "1", "stage 1": "1", "analysis": "1",
    "2": "2", "stage2": "2", "stage 2": "2", "test-spec": "2", "test_spec": "2", "test spec": "2", "req-test-spec": "2", "spec": "2",
    "3": "3", "stage3": "3", "stage 3": "3", "impl-plan": "3", "impl_plan": "3", "implementation plan": "3", "implementation_plan": "3", "plan": "3",
    "4": "4", "stage4": "4", "stage 4": "4", "impl": "4", "implementation": "4",
    "5": "5", "stage5": "5", "stage 5": "5", "test": "5", "verification": "5",
}

STAGE_TO_SKILL_DIR = {
    "analysis": "stage1-analysis",
    "test spec": "stage2-req-test-spec",
    "implementation plan": "stage3-impl-plan",
    "implementation": "stage4-implementation",
    "test": "stage5-verification",
    "final review (agent)": "stage6-final-review",
}

def inject_stage_context(stage_name_lower, config=None):
    """
    Automatic Stage-Skill & Rule Context Injection (ATT-4290 Process Improvement #3).
    Prints the target stage's SKILL.md and compact governance reminder to stdout
    whenever a parent ticket enters a lifecycle stage.
    """
    skill_dir = STAGE_TO_SKILL_DIR.get((stage_name_lower or "").strip().lower())
    if not skill_dir:
        return
    if os.environ.get("JIRA_SUPPRESS_CONTEXT_INJECTION") == "1":
        return
    if config is None:
        try:
            config = ju.get_config()
        except Exception:
            config = {}
    jira_url = config.get("JIRA_URL", "")
    if "example.atlassian.net" in jira_url or "jira.test" in jira_url:
        return

    repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
    skill_path = os.path.join(repo_root, ".agents", "skills", skill_dir, "SKILL.md")
    if not os.path.exists(skill_path):
        return

    try:
        with open(skill_path, "r", encoding="utf-8") as f:
            skill_text = f.read().strip()
        print(f"\n{'=' * 72}")
        print(f"=== AUTOMATIC STAGE CONTEXT INJECTION: {stage_name_lower.upper()} ({skill_dir}) ===")
        print(f"{'=' * 72}\n")
        print(skill_text)
        print(f"\n{'=' * 72}")
        print(ju.CORE_GOVERNANCE_REMINDER)
        print(f"{'=' * 72}\n")
    except Exception as e:
        print(f"Notice: Could not inject stage context for {skill_dir}: {e}", file=sys.stderr)

def resolve_desired_parent_stage_for_subtask(subtask_summary, subtask_done=True):
    s = (subtask_summary or "").strip().lower()
    if re.match(r'^\[analysis(?:\s*-\s*bounce\s*\d+)?\]', s):
        return "test spec" if subtask_done else "analysis"
    if re.match(r'^\[(req\s*&\s*test\s*spec|req/test\s*spec|test-spec|test\s*spec|specification|spec)(?:\s*-\s*bounce\s*\d+)?\]', s):
        return "implementation plan" if subtask_done else "test spec"
    if re.match(r'^\[(impl-plan|impl\s*plan|implementation\s*plan|design|plan)(?:\s*-\s*bounce\s*\d+)?\]', s):
        return "implementation" if subtask_done else "implementation plan"
    if re.match(r'^\[(implementation|impl)(?:\s*-\s*bounce\s*\d+)?\]', s):
        return "test" if subtask_done else "implementation"
    if re.match(r'^\[(test|verification)(?:\s*-\s*bounce\s*\d+)?\]', s):
        return "final review (agent)" if subtask_done else "test"
    return None

def sync_parent_stage_on_subtask_done(parent_key, subtask_summary, role="agent1", inject_context=True):
    desired_stage = resolve_desired_parent_stage_for_subtask(subtask_summary, True)
    if not desired_stage or not parent_key:
        return
    try:
        config = ju.get_config(role=role)
        parent_url = f"{config['JIRA_URL']}/rest/api/2/issue/{parent_key}?fields=status"
        parent_info = ju.jira_request(parent_url, role=role)
        current_parent_status = parent_info.get("fields", {}).get("status", {}).get("name", "").strip().lower()
        if current_parent_status in ("erledigt", "done", desired_stage):
            if inject_context and current_parent_status == desired_stage:
                ju.inject_stage_context(desired_stage, config=config)
            return
        if current_parent_status in ju.PARENT_STAGE_ORDER and desired_stage in ju.PARENT_STAGE_ORDER:
            curr_idx = ju.PARENT_STAGE_ORDER.index(current_parent_status)
            target_idx = ju.PARENT_STAGE_ORDER.index(desired_stage)
            if curr_idx < target_idx:
                for step_stage in ju.PARENT_STAGE_ORDER[curr_idx + 1 : target_idx + 1]:
                    ju.transition_issue(
                        parent_key,
                        step_stage,
                        role=role,
                        inject_context=(inject_context and step_stage == desired_stage)
                    )
    except Exception as e:
        print(f"Warning: Could not auto-advance parent {parent_key} to '{desired_stage}': {e}", file=sys.stderr)

def _verify_stage_subtask_has_agent2_pass(issue_key, issue_summary, fields_data, role="agent1"):
    """
    REQ-PRO-128.5: Blocks closure of stage subtasks ([Analysis]..[Test]) without an agent2 PASS verdict comment.
    Preserves summary-less / non-stage subtasks where identify_gate_number(issue_summary) is None.
    """
    if ju.identify_gate_number(issue_summary) is None:
        return
    comments = None
    comment_obj = fields_data.get("comment")
    if isinstance(comment_obj, dict) and "comments" in comment_obj:
        comments = comment_obj.get("comments") or []
    else:
        config = ju.get_config(role=role)
        c_url = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}/comment"
        c_data = ju.jira_request(c_url, role=role) or {}
        comments = c_data.get("comments", []) if isinstance(c_data, dict) else []
    agent2_verdicts = []
    for c in comments:
        body = ju.extract_text_from_comment_body(c.get("body", ""))
        if ju.classify_comment_actor_role(c, body_text=body) == "agent2":
            verdict = ju.parse_subtask_verdict_from_text(body)
            if verdict:
                agent2_verdicts.append(verdict)
    if agent2_verdicts and agent2_verdicts[-1] == "PASS":
        return
    print(
        f"ERROR: Cannot close stage subtask '{issue_key}' ({issue_summary}) without an agent2 PASS verdict comment (REQ-PRO-128.5).\n"
        f"Use 'jira_util.py --as agent2 gate-verdict {issue_key} PASS \"...\"' instead of raw 'move'.",
        file=sys.stderr,
    )
    sys.exit(1)


def cmd_move(issue_key, target_status, role="agent1", force=False):
    """CLI entrypoint for `move` (delegates to transition_issue with role-scoped Final Review (Human) guard)."""
    return ju.transition_issue(issue_key, target_status, role=role, force=force)


def transition_issue(issue_key, status_name, role="agent1", inject_context=True, allow_epic_close=False, allow_retro_close=False, repo_root=None, bug_key=None, allow_direct_human_review=None, force=False):
    config = ju.get_config(role=role)
    # Check if issue is a subtask, its current status, summary, labels, and parent
    issue_info_url = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}?fields=issuetype,status,summary,parent,comment,labels,{ju.RISK_TIER_FIELD_ID},{ju.STORY_POINTS_FIELD}"
    issue_info = ju.jira_request(issue_info_url, role=role)
    fields_data = issue_info.get("fields", {})
    is_subtask = fields_data.get("issuetype", {}).get("subtask", False)
    is_epic = fields_data.get("issuetype", {}).get("name", "").lower() == "epic" or fields_data.get("issuetype", {}).get("id") == "10001"
    current_status_name = fields_data.get("status", {}).get("name", "")
    current_status_lower = current_status_name.lower().strip()
    issue_summary = fields_data.get("summary", "")
    parent_key = fields_data.get("parent", {}).get("key")

    is_allowed_retro_close = (
        allow_retro_close
        and role == "coordinator"
        and not is_subtask
        and not is_epic
        and ju.is_per_schicht_retro_ceremony_ticket(issue_info)
    )

    normalized_input = status_name.lower().strip()
    # Strict Human Gate Guard on parent tickets: Prohibit AI agents from moving parent tickets to Erledigt / Done
    # Exceptions:
    #   - Guarded close_epic with allow_epic_close=True strictly for Epics (REQ-PRO-040)
    #   - Guarded close_retro_ticket with allow_retro_close=True strictly for per-Schicht Review & Retro (REQ-PRO-139)
    if not is_subtask and normalized_input in ["erledigt", "done", "freigabe erteilt"]:
        if not ((allow_epic_close and is_epic) or is_allowed_retro_close):
            print(f"ERROR: Transitioning parent ticket '{issue_key}' to '{status_name}' is strictly prohibited for AI agents.\n"
                  f"Moving parent tickets to 'Erledigt' is a Human Decision Gate reserved exclusively for the human user.",
                  file=sys.stderr)
            sys.exit(1)

    aliases = (
        {
            "todo": "zu erledigen", "in_progress": "in bearbeitung", "in_review": "in überprüfung",
            "review": "in überprüfung", "freigabe": "freigabe", "human": "freigabe",
            "done": "freigabe", "erledigt": "freigabe", "revision": "in bearbeitung",
            "rework": "in bearbeitung", "nochmals von vorne": "in bearbeitung",
            "überarbeitung notwendig": "in bearbeitung",
        }
        if is_subtask
        else {
            "todo": "zu erledigen", "zu erledigen": "zu erledigen", "zurück zum start": "zu erledigen",
            "1": "analysis", "stage1": "analysis", "stage 1": "analysis", "analysis": "analysis",
            "2": "test spec", "stage2": "test spec", "stage 2": "test spec", "test_spec": "test spec",
            "test spec": "test spec", "test-spec": "test spec", "req-test-spec": "test spec", "spec": "test spec",
            "3": "implementation plan", "stage3": "implementation plan", "stage 3": "implementation plan",
            "plan": "implementation plan", "impl-plan": "implementation plan", "impl_plan": "implementation plan",
            "implementation_plan": "implementation plan", "implementation plan": "implementation plan",
            "4": "implementation", "stage4": "implementation", "stage 4": "implementation",
            "implementation": "implementation", "impl": "implementation", "zurück zur implementierung": "implementation",
            "5": "test", "stage5": "test", "stage 5": "test", "test": "test",
            "testing": "test", "verification": "test",
            "final_review_agent": "final review (agent)", "final review (agent)": "final review (agent)",
            "final review agent": "final review (agent)", "agent_review": "final review (agent)",
            "agent review": "final review (agent)", "stage6": "final review (agent)", "stage 6": "final review (agent)",
            "final_review": "final review (human)", "final review": "final review (human)",
            "final_review_human": "final review (human)", "final review (human)": "final review (human)",
            "final review human": "final review (human)", "review": "final review (human)",
            "human": "final review (human)", "human_review": "final review (human)",
            "human review": "final review (human)", "i.o.": "final review (human)",
            "revision": "implementation", "rework": "implementation",
        }
    )
    if not is_subtask and ((allow_epic_close and is_epic) or is_allowed_retro_close):
        aliases.update({"erledigt": "erledigt", "done": "erledigt", "freigabe": "erledigt", "close": "erledigt", "closed": "erledigt"})
    normalized_target = aliases.get(normalized_input, normalized_input)
    can_human_review = (role in ("agent2", "coordinator")) if allow_direct_human_review is None else bool(allow_direct_human_review)
    if not is_subtask and normalized_target == "final review (human)" and not can_human_review:
        print(f"ERROR: Role '{role}' cannot move parent ticket '{issue_key}' directly to 'Final Review (Human)' (restricted to coordinator/agent2).", file=sys.stderr)
        sys.exit(1)

    # Complexity split guardrail on parent tickets (Fibonacci scale: 0-5 SP direct, 8 SP PO decision, > 8 SP mandatory split)
    if not is_subtask and (
        normalized_target == "analysis"
        or (current_status_lower == "zu erledigen" and normalized_target in ju.PARENT_STAGE_ORDER[1:])
    ):
        sp = fields_data.get(ju.STORY_POINTS_FIELD)
        if sp is not None:
            try:
                sp_float = float(sp)
                sp_disp = int(sp_float) if sp_float.is_integer() else sp_float
                if sp_float > float(ju.PO_DECISION_ANALYSIS_SP) and not force:
                    print(
                        f"ERROR: Ticket '{issue_key}' is estimated at {sp_disp} Story Points (> {ju.PO_DECISION_ANALYSIS_SP} SP).\n"
                        f"In the Agile Agentic ASPICE (AAA) workflow, Story Points follow the Fibonacci scale (0, 1, 2, 3, 5, 8, 13, 21): "
                        f"0–{ju.MAX_DIRECT_ANALYSIS_SP} SP are allowed directly, {ju.PO_DECISION_ANALYSIS_SP} SP requires a PO decision, "
                        f"and tickets > {ju.PO_DECISION_ANALYSIS_SP} SP (13, 21 SP) MUST be split into smaller atomic tickets before entering Analysis or an active sprint.\n"
                        f"Mandatory action: Split '{issue_key}' into smaller Fibonacci child tickets before moving to Analysis (or pass --force if an explicit human exception was granted).",
                        file=sys.stderr,
                    )
                    sys.exit(1)
                elif sp_float > float(ju.MAX_DIRECT_ANALYSIS_SP):
                    print(
                        f"NOTE: Ticket '{issue_key}' is estimated at {sp_disp} SP (PO-decision tier; implicit approval via 'Vom PO Freigegeben' / active sprint placement). "
                        f"If Stage 1 analysis uncovers > {ju.PO_DECISION_ANALYSIS_SP} SP scope, split before Stage 2."
                    )
            except (ValueError, TypeError) as _exc:
                _log_swallowed_exception("stage_transitions.transition_issue:243", _exc)

    # Idempotent check if already in target status
    if current_status_lower == normalized_target or (is_subtask and normalized_target == "freigabe" and current_status_lower == "erledigt"):
        print(f"{issue_key} is already in '{current_status_name}'.")
        if current_status_lower == "final review (human)" and not is_subtask:
            ju.assign_issue(issue_key, "human", role=role)
        elif current_status_lower == "final review (agent)" and not is_subtask:
            ju.assign_issue(issue_key, "agent2", role=role)
        if is_subtask and (normalized_target == "freigabe" or current_status_lower == "erledigt"):
            _verify_stage_subtask_has_agent2_pass(issue_key, issue_summary, fields_data, role=role)
            sync_parent_stage_on_subtask_done(parent_key, issue_summary, role=role, inject_context=inject_context)
        return

    url = f"{config['JIRA_URL']}/rest/api/3/issue/{issue_key}/transitions"
    data = ju.jira_request(url, role=role)
    available_transitions = data.get("transitions", [])

    chosen_trans = None
    # Pass 1: exact match on target status name
    for t in available_transitions:
        target_name = t.get("to", {}).get("name", "").lower()
        if normalized_target == target_name:
            chosen_trans = t
            break

    # Pass 2: exact match on transition name
    if not chosen_trans:
        for t in available_transitions:
            trans_name = t.get("name", "").lower()
            if normalized_target == trans_name:
                chosen_trans = t
                break

    # Multi-hop forward stepping along PARENT_STAGE_ORDER for Lean AAA v2 (Rule 2.4: tier-b/tier-c live
    # board visibility, e.g. Zu erledigen -> Implementation -> Test -> Final Review (Agent)).
    # Checked BEFORE Pass 3 substring matching so "implementation" never stops prematurely on "Implementation Plan",
    # and strictly capped at 'final review (agent)' so Stage 6 Cold Review can never be skipped.
    if not chosen_trans and not is_subtask:
        max_auto_hop_idx = ju.PARENT_STAGE_ORDER.index("final review (agent)")
        if current_status_lower in ju.PARENT_STAGE_ORDER and normalized_target in ju.PARENT_STAGE_ORDER:
            curr_idx = ju.PARENT_STAGE_ORDER.index(current_status_lower)
            target_idx = ju.PARENT_STAGE_ORDER.index(normalized_target)
            if curr_idx + 1 < target_idx <= max_auto_hop_idx:
                for step_stage in ju.PARENT_STAGE_ORDER[curr_idx + 1 : target_idx + 1]:
                    ju.transition_issue(
                        issue_key,
                        step_stage,
                        role=role,
                        inject_context=(inject_context and step_stage == normalized_target),
                        allow_epic_close=allow_epic_close,
                        repo_root=repo_root,
                        force=force,
                    )
                return

    # Narrow 2-hop auto-step for guarded per-Schicht Review & Retro closure (ATT-10812 / ATT-10824):
    # Feature ceremony tickets in 'Zu erledigen' lack a direct transition to 'Erledigt' and must step
    # through 'Final Review (Human)' before closing to 'Erledigt'.
    if (
        not chosen_trans
        and is_allowed_retro_close
        and normalized_target == "erledigt"
        and current_status_lower != "final review (human)"
    ):
        has_human_review_hop = any(
            t.get("to", {}).get("name", "").lower() == "final review (human)"
            for t in available_transitions
        )
        if has_human_review_hop:
            ju.transition_issue(
                issue_key,
                "final review (human)",
                role=role,
                inject_context=False,
                allow_retro_close=True,
                allow_direct_human_review=True,
                repo_root=repo_root,
                force=force,
            )
            return ju.transition_issue(
                issue_key,
                "erledigt",
                role=role,
                inject_context=False,
                allow_retro_close=True,
                allow_direct_human_review=True,
                repo_root=repo_root,
                force=force,
            )

    # Pass 3: substring match on target status name
    if not chosen_trans:
        for t in available_transitions:
            target_name = t.get("to", {}).get("name", "").lower()
            if normalized_target in target_name:
                chosen_trans = t
                break

    # Pass 4: substring match on transition name (skip negative/rejection transitions like 'n.i.o.' unless requested)
    if not chosen_trans:
        for t in available_transitions:
            trans_name = t.get("name", "").lower()
            if "n.i.o." in trans_name and "n.i.o." not in normalized_target:
                continue
            if normalized_target in trans_name:
                chosen_trans = t
                break

    if not chosen_trans:
        avail_str = ", ".join([f"'{t['name']}' -> '{t.get('to', {}).get('name')}' (id {t['id']})" for t in available_transitions])
        print(f"Error: Cannot transition '{issue_key}' to '{status_name}'. Available transitions: {avail_str}", file=sys.stderr)
        sys.exit(1)

    target_name = chosen_trans.get("to", {}).get("name", "").lower()
    trans_name = chosen_trans.get("name", "").lower()
    if not is_subtask and target_name == "final review (human)" and not can_human_review:
        print(f"ERROR: Role '{role}' cannot transition parent ticket '{issue_key}' directly to 'Final Review (Human)'.", file=sys.stderr)
        sys.exit(1)
    if not is_subtask and (target_name == "erledigt" or trans_name == "freigabe erteilt"):
        if not ((allow_epic_close and is_epic) or is_allowed_retro_close):
            print(f"ERROR: Transition '{chosen_trans['name']}' to '{chosen_trans.get('to', {}).get('name')}' is strictly prohibited for AI agents on parent tickets.\n"
                  f"This transition is a Human Decision Gate reserved exclusively for the human user.", file=sys.stderr)
            sys.exit(1)

    if not is_subtask and target_name in ("final review (agent)", "final review (human)"):
        comments = issue_info.get("comments") or fields_data.get("comment", {}).get("comments", []) or []
        _enforce_auto_gate_before_stage6(
            issue_key,
            fields_data,
            comments,
            action_label=f"move -> '{target_name}'",
            config=config,
            repo_root=repo_root,
            exit_on_fail=True,
        )

    if not is_subtask and target_name == "final review (human)" and not allow_direct_human_review:
        if not (is_epic or ju.is_per_schicht_retro_ceremony_ticket(issue_info) or ju.is_weekly_retro_ticket(issue_info) or _has_non_fix_bug_resolution(fields_data)):
            s6_comments = issue_info.get("comments") or fields_data.get("comment", {}).get("comments", []) or []
            if not any(ju.FINAL_REVIEW_PASS_RE.search(t) or ju.FINAL_REVIEW_ESCALATED_RE.search(t) for t in (ju.extract_text_from_comment_body(c.get("body", "")) for c in s6_comments)):
                print(f"ERROR: Parent ticket '{issue_key}' cannot move to 'Final Review (Human)' without a Stage 6 PASS or ESCALATED verdict (REQ-PRO-180.1).", file=sys.stderr)
                sys.exit(1)
    if not is_subtask and target_name == "final review (human)" and ju._is_bug_issue(fields_data):
        ju._verify_bug_ready_for_human_review(issue_key, role=role)

    if is_subtask and (target_name in ("erledigt", "done", "closed") or trans_name == "freigabe" or normalized_target == "freigabe"):
        _verify_stage_subtask_has_agent2_pass(issue_key, issue_summary, fields_data, role=role)

    trans_id = chosen_trans["id"]
    ju.jira_request(url, method="POST", payload={"transition": {"id": trans_id}}, role=role)
    target_status = chosen_trans.get("to", {}).get("name", status_name)
    print(f"Successfully moved {issue_key} to '{target_status}' via transition '{chosen_trans['name']}'.")

    # Auto-assign based on target workflow stage
    norm_target_lower = target_name.lower()
    if norm_target_lower == "final review (agent)":
        ju.assign_issue(issue_key, "agent2", role=role)
    elif norm_target_lower == "final review (human)" or ("human" in norm_target_lower and not is_subtask):
        ju.assign_issue(issue_key, "human", role=role)
    elif "überprüfung" in norm_target_lower or "review" in norm_target_lower:
        ju.assign_issue(issue_key, "agent2", role=role)
    elif "bearbeitung" in norm_target_lower or "progress" in norm_target_lower or norm_target_lower in ("implementation", "analysis", "test", "zu erledigen"):
        ju.assign_issue(issue_key, "agent1", role=role)

    # Automatic Stage-Skill & Rule Context Injection when parent ticket enters a lifecycle stage
    if not is_subtask and inject_context and norm_target_lower in STAGE_TO_SKILL_DIR:
        ju.inject_stage_context(norm_target_lower, config=config)

    # Mandate ("Move main ticket forward once the sub-ticket is finished"):
    # When a stage subtask transitions to Erledigt, synchronously advance its parent ticket to the next stage column.
    if is_subtask and (norm_target_lower == "erledigt" or trans_name == "freigabe"):
        sync_parent_stage_on_subtask_done(parent_key, issue_summary, role=role, inject_context=inject_context)

    # ATT-9516 / REQ-PRO-142.2: Auto-revert [Verified] REQ/TST specs when PO rejects a parent ticket
    # from Final Review (Human) or Erledigt back to rework/rejected status.
    if (
        not is_subtask
        and current_status_lower in ({"final review (human)", "final review"} | ju.ACCEPTED_RELEASE_STATUSES)
        and (norm_target_lower in ju.REJECTION_REWORK_TARGET_STATUSES or "n.i.o." in trans_name)
    ):
        ju._auto_revert_verified_specs(
            issue_key,
            defect_key=bug_key,
            reason=f"PO rejection / rework transition ({current_status_name} -> {target_status})",
            repo_root=repo_root,
        )

def auto_verify_living_docs_on_stage5(parent_key, repo_root=None):
    """
    Automatically flips 'Planned' / 'Implemented' status cells and multi-line headings
    to 'Verified' across docs/requirements.md, docs/tests.md, docs/requirements/*.md, and docs/tests/*.md
    when submitting Stage 5 (Rule 60), conditioned on machine-readable test evidence (REQ-PRO-099.4).
    Unbacked or failing items remain or are updated to [Implemented].
    """
    if not parent_key:
        return 0
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    status_words = r"(?:Planned|Specified|In\s+Progress|Draft|Implemented)"
    trailing_planned_re = re.compile(
        r"\|\s*(?:Status:\s*)?" + status_words + r"(?:\s*\([^)]*\))?\s*\|(\s*)$",
        re.IGNORECASE,
    )
    inline_planned_key_re = re.compile(
        r"(?:Status:\s*)?" + status_words + r"\s*\(\s*" + re.escape(parent_key) + r"\s*\)",
        re.IGNORECASE,
    )
    heading_planned_key_re = re.compile(
        r"^(#{2,4}\s*(?:REQ|TST)-[A-Z0-9_.-]+:.*?\[)(?:Status:\s*)?" + status_words + r"\s*\(\s*" + re.escape(parent_key) + r"\s*\)(\])",
        re.IGNORECASE,
    )
    heading_planned_gen_re = re.compile(
        r"^(#{2,4}\s*(?:REQ|TST)-[A-Z0-9_.-]+:.*?\[)(?:Status:\s*)?" + status_words + r"(\])",
        re.IGNORECASE,
    )
    bullet_planned_key_re = re.compile(
        r"(\*\*(?:Status|Verification Status)\*\*:\s*)(?:Status:\s*)?" + status_words + r"\s*\(\s*" + re.escape(parent_key) + r"\s*\)",
        re.IGNORECASE,
    )

    # Pre-cache test evidence
    cached_results = None
    cached_tags = None
    if ju.has_verified_test_evidence is not None:
        try:
            if ju.parse_junit_xml_results is not None:
                parsed = ju.parse_junit_xml_results(repo_root=repo_root)
                # Keep cached_results=None when no local JUnit XMLs exist so has_verified_test_evidence()
                # can fall back to the archived weekly baseline JSON (ATT-9515 Bounce 1).
                cached_results = parsed if (parsed and parsed.get("testcases")) else None
            if ju.extract_test_code_tags is not None:
                cached_tags = ju.extract_test_code_tags(repo_root=repo_root)
        except Exception as e:
            print(f"Notice: Test result pre-caching encountered: {e}", file=sys.stderr)

    # Collect target files
    target_files = ["docs/requirements.md", "docs/tests.md"]
    for shard_dir in ("docs/requirements", "docs/tests"):
        abs_shard_dir = os.path.join(repo_root, shard_dir)
        if os.path.isdir(abs_shard_dir):
            for fname in sorted(os.listdir(abs_shard_dir)):
                if fname.endswith(".md"):
                    target_files.append(os.path.join(shard_dir, fname))

    # Pre-parse REQ to TST mapping from requirements shards
    req_to_tsts = {}
    for shard_file in target_files:
        if "docs/requirements/" in shard_file:
            abs_p = os.path.join(repo_root, shard_file)
            if os.path.exists(abs_p):
                try:
                    with open(abs_p, "r", encoding="utf-8") as f:
                        cur_req = None
                        for l in f:
                            m_h = re.match(r"^#{2,4}\s*(REQ-[A-Z0-9_.-]+)", l)
                            if m_h:
                                cur_req = m_h.group(1)
                            elif cur_req and "- **Tests**:" in l:
                                refs = re.findall(r"TST-[A-Z]+-[0-9]+", l)
                                req_to_tsts[cur_req] = refs
                except Exception as _exc:
                    _log_swallowed_exception("stage_transitions.auto_verify_living_docs_on_stage5:471", _exc)

    def check_spec_verified(spec_id, block_text=""):
        if not spec_id or ju.has_verified_test_evidence is None:
            return True, "verifier not available"
        if spec_id.startswith("TST-"):
            return ju.has_verified_test_evidence(
                spec_id,
                repo_root=repo_root,
                test_results=cached_results,
                code_tags=cached_tags,
            )
        elif spec_id.startswith("REQ-"):
            m_tests = re.search(r"-\s*\*\*Tests\*\*:\s*([^\n]+)", block_text)
            tst_refs = re.findall(r"TST-[A-Z]+-[0-9]+", m_tests.group(1)) if m_tests else req_to_tsts.get(spec_id, [])
            if not tst_refs:
                return False, "No valid test specifications cited"
            for t in tst_refs:
                ok, reason = ju.has_verified_test_evidence(
                    t,
                    repo_root=repo_root,
                    test_results=cached_results,
                    code_tags=cached_tags,
                )
                if not ok:
                    return False, f"Cited test {t} lacks verified evidence: {reason}"
            return True, "All cited tests have verified evidence"
        return True, "non-REQ/TST specification"

    heading_planned_any_re = re.compile(
        r"^(#{2,4}\s*(?:REQ|TST)-[A-Z0-9_.-]+:.*?\[)(?:Status:\s*)?"
        + status_words
        + r"(?:\s*\([^)]*\))?(\])(?:[ \t]*\(Reverted:[^)]*\))?",
        re.IGNORECASE,
    )
    bullet_planned_any_re = re.compile(
        r"(\*\*(?:Status|Verification Status)\*\*:\s*)(?:Status:\s*)?" + status_words + r"(?:\s*\([^)]*\))?",
        re.IGNORECASE,
    )

    total_updated = 0
    for rel_path in target_files:
        abs_path = os.path.join(repo_root, rel_path)
        if not os.path.exists(abs_path):
            continue
        try:
            with open(abs_path, "r", encoding="utf-8") as f:
                lines = f.readlines()
            updated_count = 0
            new_lines = []
            for line in lines:
                new_line = line
                if line.lstrip().startswith("|") and trailing_planned_re.search(line):
                    if parent_key in line or "Planned (" not in line:
                        m_row_id = re.search(r"\b((?:REQ|TST)-[A-Z0-9_.-]+)\b", line)
                        row_spec_id = m_row_id.group(1) if m_row_id else ""
                        is_ver, _ = check_spec_verified(row_spec_id, line)
                        target_status = "Verified" if is_ver else "Implemented"
                        new_line = trailing_planned_re.sub(rf"| {target_status} |\1", line)

                if new_line != line:
                    updated_count += 1
                new_lines.append(new_line)

            # Multi-line heading block support: process each specification section
            sec_indices = [
                idx for idx, l in enumerate(new_lines)
                if re.match(r"^#{2,4}\s*(?:REQ|TST)-", l)
            ]
            sec_indices.append(len(new_lines))
            for i in range(len(sec_indices) - 1):
                s_idx = sec_indices[i]
                e_idx = sec_indices[i + 1]
                block_text = "".join(new_lines[s_idx:e_idx])
                if parent_key in block_text:
                    orig_hdr = new_lines[s_idx]
                    m_id = re.match(r"^#{2,4}\s*((?:REQ|TST)-[A-Z0-9_.-]+)", orig_hdr)
                    spec_id = m_id.group(1) if m_id else ""
                    is_ver, reason = check_spec_verified(spec_id, block_text)
                    target_status = "Verified" if is_ver else "Implemented"
                    if not is_ver:
                        print(f"Notice: {spec_id} lacks verified passing test evidence ({reason}); remaining [{target_status}] (REQ-PRO-099.4).")
                    mod_hdr = heading_planned_any_re.sub(rf"\g<1>{target_status}\2", orig_hdr)
                    if mod_hdr != orig_hdr:
                        new_lines[s_idx] = mod_hdr
                        updated_count += 1
                    for b_idx in range(s_idx + 1, e_idx):
                        b_line = new_lines[b_idx]
                        if bullet_planned_any_re.search(b_line):
                            new_b_line = bullet_planned_any_re.sub(rf"\g<1>{target_status}", b_line)
                            if new_b_line != b_line:
                                new_lines[b_idx] = new_b_line
                                updated_count += 1

            if updated_count > 0:
                updated_text = "".join(new_lines)
                if ju.bump_work_product_header_on_edit is not None:
                    updated_text = ju.bump_work_product_header_on_edit(
                        updated_text, rel_path, repo_root=repo_root
                    )
                with open(abs_path, "w", encoding="utf-8") as f:
                    f.write(updated_text)
                print(f"Auto-updated {updated_count} row(s) in {rel_path} for {parent_key}.")
                total_updated += updated_count
        except Exception as e:
            print(f"Warning: Could not auto-update {rel_path} for {parent_key}: {e}", file=sys.stderr)

    recalculate_master_index_tables(repo_root=repo_root)
    return total_updated

def recalculate_master_index_tables(repo_root=None):
    """
    Delegates master index recalculation & governed version bumping to
    verify_requirement_governance.recalculate_master_index_tables (REQ-PRO-120).
    """
    if ju._gov_recalculate_master_index_tables is not None:
        return ju._gov_recalculate_master_index_tables(repo_root=repo_root)
    from verify_requirement_governance import recalculate_master_index_tables as _recalc
    return _recalc(repo_root=repo_root)

CLOSED_SUBTASK_STATUSES = ("erledigt", "done", "closed", "resolved")
REOPEN_TARGET_STATUSES = ("in bearbeitung", "in progress", "zu erledigen", "to do", "open", "reopened")


def _find_subtask_transition(subtask_key, target_statuses, config, role="agent1"):
    """Queries /rest/api/3/issue/{key}/transitions and returns first transition matching target_statuses, or None."""
    try:
        t_url = f"{config['JIRA_URL']}/rest/api/3/issue/{subtask_key}/transitions"
        data = ju.jira_request(t_url, role=role)
        for t in (data or {}).get("transitions", []):
            to_name = ((t.get("to") or {}).get("name") or "").strip().lower()
            t_name = (t.get("name") or "").strip().lower()
            if to_name in target_statuses or t_name in ("reopen", "wiedereröffnen"):
                return t
    except Exception as _exc:
        _log_swallowed_exception("stage_transitions._find_subtask_transition:606", _exc)
    return None


def _resolve_bounce_stage_ids(norm_bounce_target):
    """Returns ordered stage IDs that must be reopened/reset when bouncing to norm_bounce_target."""
    target = (norm_bounce_target or "implementation").strip().lower()
    if target in ("5", "stage5", "stage 5", "test", "testing", "verification"):
        return ("5",)
    if target in ("4", "stage4", "stage 4", "impl", "implementation", "zurück zur implementierung", "revision", "rework"):
        return ("4", "5")
    if target in ("3", "stage3", "stage 3", "plan", "impl-plan", "impl_plan", "implementation plan", "implementation_plan"):
        return ("3", "4", "5")
    if target in ("2", "stage2", "stage 2", "test spec", "test_spec", "test-spec", "req-test-spec", "spec"):
        return ("2", "3", "4", "5")
    return ("1", "2", "3", "4", "5")


def _resolve_auto_gate_repo_root(repo_root=None, config=None):
    """Resolve repo root for auto_gate evidence lookup, skipping real disk in mock-URL unit tests."""
    if repo_root is not None:
        return repo_root
    jira_url = str((config or {}).get("JIRA_URL", "") or "")
    if jira_url.startswith(("https://example.", "https://mock.")):
        return None
    return os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))


def _has_non_fix_bug_resolution(fields_data):
    """Return True if the issue carries a non-code bug resolution label (duplicate/rejected/cannot-reproduce)."""
    labels = fields_data.get("labels") or [] if isinstance(fields_data, dict) else []
    return any(str(lbl).strip().lower() in ju.NON_FIX_RESOLUTION_LABELS for lbl in labels)


def _evaluate_auto_gate_status(ticket_key, comments, repo_root=None):
    """
    Evaluate auto_gate readiness for a ticket from Jira [auto-gate:...] comments and
    the local SHA-256 verified evidence bundle at docs/engineering/test_evidence/tickets/<KEY>/.
    Returns (has_pass: bool, has_unresolved_fail: bool, reason: str).
    """
    auto_gate_marker_re = re.compile(
        rf"\[auto-gate:{re.escape(ticket_key)}:[^\]\r\n]+:(PASS|FAIL)\]",
        re.IGNORECASE,
    )
    latest_comment_verdict = None
    latest_comment_dt = None
    for c in (comments or []):
        body = ju.extract_text_from_comment_body((c or {}).get("body", ""))
        if not body:
            continue
        if (
            ju.FINAL_REVIEW_PASS_RE.search(body)
            or ju.FINAL_REVIEW_BOUNCE_RE.search(body)
            or ju.FINAL_REVIEW_ESCALATED_TAG in body
        ):
            continue
        matches = list(auto_gate_marker_re.finditer(body))
        if matches:
            latest_comment_verdict = matches[-1].group(1).upper()
            latest_comment_dt = ju._parse_jira_timestamp_utc((c or {}).get("created"))

    has_verified_bundle = False
    bundle_verdict = None
    bundle_dt = None
    if repo_root:
        has_verified_bundle = ju._has_verified_ticket_evidence_bundle(ticket_key, repo_root)
        summary_path = os.path.join(
            repo_root, "docs", "engineering", "test_evidence", "tickets", ticket_key, "evidence_summary.json"
        )
        if os.path.isfile(summary_path):
            try:
                with open(summary_path, "r", encoding="utf-8") as sf:
                    summary_data = json.load(sf)
                if isinstance(summary_data, dict):
                    bundle_verdict = str(summary_data.get("verdict") or "").strip().upper() or None
                    bundle_dt = ju._parse_jira_timestamp_utc(summary_data.get("run_started_utc"))
            except Exception:
                bundle_verdict = None

    if latest_comment_verdict == "PASS":
        if (
            bundle_verdict == "FAIL"
            and bundle_dt is not None
            and latest_comment_dt is not None
            and bundle_dt > latest_comment_dt
        ):
            return (
                False,
                True,
                f"Latest local evidence bundle for {ticket_key} recorded FAIL after Jira auto-gate PASS.",
            )
        return True, False, f"Verified [auto-gate:{ticket_key}:...:PASS] in Jira comments."

    if has_verified_bundle:
        if (
            latest_comment_verdict == "FAIL"
            and latest_comment_dt is not None
            and bundle_dt is not None
            and latest_comment_dt > bundle_dt
        ):
            return (
                False,
                True,
                f"Latest Jira auto-gate marker for {ticket_key} is FAIL (newer than local PASS evidence bundle).",
            )
        return True, False, f"Verified PASS evidence bundle at docs/engineering/test_evidence/tickets/{ticket_key}/."

    if latest_comment_verdict == "FAIL" or bundle_verdict == "FAIL":
        return (
            False,
            True,
            f"Unresolved auto-gate FAIL on {ticket_key} with no passing auto-gate or verified PASS evidence bundle.",
        )

    return (
        False,
        False,
        f"No [auto-gate:{ticket_key}:...:PASS] comment and no verified PASS evidence bundle found for {ticket_key}.",
    )


def _enforce_auto_gate_before_stage6(
    ticket_key,
    fields_data,
    comments,
    action_label,
    config=None,
    repo_root=None,
    exit_on_fail=True,
):
    """
    ATT-10568: Prevent tier-b/tier-c tickets (and any ticket with an unresolved auto-gate FAIL)
    from entering Stage 6, passing Stage 6, or squash-merging onto sprint/* without passing
    auto_gate / verified PASS evidence bundle.
    """
    if _has_non_fix_bug_resolution(fields_data):
        return True, "Non-fix bug resolution exempted."

    ticket_tier = ju.extract_risk_tier(fields_data)
    eff_repo_root = _resolve_auto_gate_repo_root(repo_root=repo_root, config=config)
    has_pass, has_unresolved_fail, ag_reason = _evaluate_auto_gate_status(
        ticket_key, comments, repo_root=eff_repo_root
    )
    require_pass = (action_label == "submit-tier-c") or (ticket_tier in ("tier-b", "tier-c"))
    blocked = (require_pass and not has_pass) or has_unresolved_fail
    if not blocked:
        return True, ag_reason

    tier_disp = ticket_tier or "unclassified"
    msg = (
        f"Blocked {action_label} for '{ticket_key}' ({tier_disp}) (ATT-10568): {ag_reason} "
        f"Run 'python3 tools/auto_gate.py --ticket {ticket_key} --tier {ticket_tier or 'tier-c'} "
        f"--base-ref <SPRINT_BRANCH> --write-bundle --advance-jira' and achieve a PASS verdict first."
    )
    if exit_on_fail:
        print(f"Error: {msg}", file=sys.stderr)
        sys.exit(1)
    return False, msg


def submit_tier_c(parent_key, text_or_file, role="agent1", repo_root=None):
    """
    ATT-9542 / ATT-10568: Tier C Fast Lane submission.
    Verifies the parent ticket carries label 'tier-c' AND has a passing auto_gate
    ([auto-gate:...:PASS] or verified PASS evidence bundle), posts a concise implementation/test/screenshot
    summary comment on the parent ticket without creating stage documents or Stages 1-5 subtasks,
    and moves the parent directly to 'Final Review (Agent)' (assigned to agent2) for 1x Stage 6 Flash review.
    """
    ju._reject_qa_role_for_non_audit(role, "authoring via submit-tier-c")
    if text_or_file.startswith("@") and os.path.exists(text_or_file[1:]):
        with open(text_or_file[1:], "r", encoding="utf-8") as f:
            summary_text = f.read()
    else:
        summary_text = text_or_file

    config = ju.get_config(role=role)
    parent_url = f"{config['JIRA_URL']}/rest/api/2/issue/{parent_key}?fields=summary,status,labels,comment,{ju.RISK_TIER_FIELD_ID}"
    parent_info = ju.jira_request(parent_url, role=role)
    parent_fields = parent_info.get("fields") or {}
    tier = ju.extract_risk_tier(parent_fields)
    if tier != "tier-c":
        print(
            f"Error: submit-tier-c is strictly restricted to 'tier-c' tickets (ATT-9542). "
            f"'{parent_key}' has risk tier '{tier or 'unclassified'}'.",
            file=sys.stderr,
        )
        sys.exit(1)

    comments = parent_info.get("comments") or parent_fields.get("comment", {}).get("comments", []) or []
    _enforce_auto_gate_before_stage6(
        parent_key,
        parent_fields,
        comments,
        action_label="submit-tier-c",
        config=config,
        repo_root=repo_root,
        exit_on_fail=True,
    )

    actor_prov_line = ""
    actor_meta = ju.resolve_actor_agentapi_metadata()
    env_model = (os.environ.get("AGENT_MODEL") or "").strip() or (os.environ.get("ATT_AGENT_MODEL") or "").strip()
    eff_actor_model = env_model or actor_meta.get("model")
    if eff_actor_model and eff_actor_model.lower() not in ("none", "null", "unspecified"):
        prov_parts = [f"role={role}", f"model={ju._sanitize_provenance_token(eff_actor_model, max_len=128)}"]
        eff_vendor = actor_meta.get("vendor") or ju.infer_vendor_for_model(eff_actor_model)
        if eff_vendor:
            prov_parts.append(f"vendor={eff_vendor}")
        if actor_meta.get("conv_id"):
            prov_parts.append(f"conv_id={actor_meta['conv_id']}")
        if actor_meta.get("plan_model"):
            prov_parts.append(f"plan_model={actor_meta['plan_model']}")
        actor_prov_line = f"\n\n[ACTOR-PROVENANCE {' '.join(prov_parts)}]"

    ju.add_comment(
        parent_key,
        f"*Tier C Fast Lane Submission (ATT-9542)* (tests + Stage 6 Flash review only; zero stage documents):\n\n{summary_text}{actor_prov_line}",
        role=role,
    )
    trans_kwargs = {"role": role, "inject_context": False}
    if repo_root is not None:
        trans_kwargs["repo_root"] = repo_root
    ju.transition_issue(parent_key, "final review (agent)", **trans_kwargs)
    print(f"TIER_C_SUBMITTED: {parent_key} moved directly to 'Final Review (Agent)' for Stage 6 Flash review.")
    return parent_key


def submit_stage(parent_key, stage_arg, text_or_file, summary_override=None, role="agent1", author=None, bypass_authorship=False):
    """
    Composite Stage-Submission Command for agent1 (ATT-4290 Process Improvement #2).
    1. Resolves stage (1..5) and ensures parent ticket is in the matching stage status.
    2. If stage == 5, automatically flips Planned -> Verified in docs/requirements.md and docs/tests.md.
    3. Enforces separated authorship (Stage N+1 author != Gate N reviewer) (REQ-PRO-107.1).
    4. Finds existing active/reopenable stage sub-task under parent_key or creates a numbered
       bounce subtask (when Erledigt exposes transitions:[]) with --add-to-sprint.
    5. Updates the sub-task description with text_or_file.
    6. Transitions the sub-task to 'In Überprüfung' (in_review) and outputs SUBTASK_KEY.
    """
    ju._reject_qa_role_for_non_audit(role, "authoring via submit-stage", author=author)
    if bypass_authorship and (role or "").strip().lower() in ("agent1", "agent2", "qa"):
        print(f"Error: Role '{role}' is prohibited from using --bypass-authorship on submit-stage (REQ-PRO-107.1 / ATT-10278).", file=sys.stderr)
        sys.exit(1)
    stage_id = STAGE_ALIASES.get((stage_arg or "").strip().lower())
    if not stage_id or stage_id not in ju.STAGE_SPECS:
        print(f"Error: Invalid stage '{stage_arg}'. Use 1|analysis, 2|test-spec, 3|impl-plan, 4|impl, or 5|test.", file=sys.stderr)
        sys.exit(1)

    if stage_id == "5":
        ju.auto_verify_living_docs_on_stage5(parent_key)

    spec = ju.STAGE_SPECS[stage_id]
    try:
        description_text = ju.resolve_text_input(text_or_file)
    except ValueError as err:
        print(f"Error: {err}", file=sys.stderr)
        sys.exit(1)
    is_clean, clean_errors = ju.validate_clean_review_text(description_text, context=f"Stage {stage_id} deliverable")
    if not is_clean:
        print(f"Error: Stage {stage_id} submission rejected for {parent_key} (ATT-9519):", file=sys.stderr)
        for err in clean_errors:
            print(f"  - {err}", file=sys.stderr)
        sys.exit(1)

    config = ju.get_config(role=role)
    parent_url = f"{config['JIRA_URL']}/rest/api/2/issue/{parent_key}?fields=summary,status,subtasks,comment"
    parent_info = ju.jira_request(parent_url, role=role)
    parent_fields = parent_info.get("fields", {})
    parent_summary = parent_fields.get("summary", "")
    current_parent_status = parent_fields.get("status", {}).get("name", "").strip().lower()
    desired_parent_stage = spec["parent_stage"]
    subtasks = parent_fields.get("subtasks", [])

    # REQ-PRO-107.1: Separated Gate N -> Stage N+1 Authorship Guard (use active/latest matching subtask)
    if int(stage_id) > 1 and not bypass_authorship:
        preceding_stage_id = str(int(stage_id) - 1)
        preceding_spec = ju.STAGE_SPECS.get(preceding_stage_id)
        if preceding_spec:
            preceding_reviewer = None
            matching_preceding = [
                st for st in subtasks
                if re.search(preceding_spec["pattern"], st.get("fields", {}).get("summary", "").strip(), re.IGNORECASE)
            ]
            active_preceding = [
                st for st in matching_preceding
                if (st.get("fields", {}).get("status", {}).get("name", "") or "").strip().lower() not in CLOSED_SUBTASK_STATUSES
            ]
            chosen_preceding = active_preceding[-1] if active_preceding else (matching_preceding[-1] if matching_preceding else None)
            if chosen_preceding:
                st_fields = chosen_preceding.get("fields") or {}
                st_assignee = st_fields.get("assignee")
                if not st_assignee:
                    # Jira Cloud REST v2 omits assignee from subtasks in parent query; fetch directly (REQ-PRO-107.1)
                    st_key = chosen_preceding.get("key")
                    if st_key:
                        try:
                            subtask_data = ju.jira_request(f"{config['JIRA_URL']}/rest/api/2/issue/{st_key}?fields=assignee", role=role)
                            st_assignee = (subtask_data.get("fields") or {}).get("assignee")
                        except Exception as _exc:
                            _log_swallowed_exception("stage_transitions.submit_stage:904", _exc)
                if not st_assignee:
                    st_assignee = {}
                preceding_reviewer = (
                    st_assignee.get("displayName")
                    or st_assignee.get("name")
                    or st_assignee.get("accountId")
                    or "agent2"
                )
            caller_author = author or os.environ.get("JIRA_ACTOR") or role
            if preceding_reviewer and caller_author:
                def norm_id(s):
                    clean = re.sub(r'[\s_-]+', '', str(s or '').lower())
                    if 'agent2' in clean or 'reviewer' in clean or 'auditor' in clean:
                        return 'agent2'
                    if 'agent1' in clean or 'implementer' in clean or 'author' in clean:
                        return 'agent1'
                    return clean

                norm_author = norm_id(caller_author)
                norm_reviewer = norm_id(preceding_reviewer)
                if norm_author and norm_reviewer and norm_author == norm_reviewer:
                    print(
                        f"Error: Separated authorship violation (REQ-PRO-107.1). Stage {stage_id} author '{caller_author}' matches Gate {preceding_stage_id} reviewer '{preceding_reviewer}' on parent {parent_key}. In accordance with ASPICE 4.0 SUP.1, stage authorship and gate review must be separated across distinct actors.",
                        file=sys.stderr,
                    )
                    sys.exit(1)

    # REQ-PRO-109.1 / ATT-8154: Strict predecessor stage validation (prevent multi-stage skipping)
    if stage_id == "1":
        # Rule 78: JIT transition from 'zu erledigen' to 'analysis' allowed for Stage 1
        if current_parent_status in ("zu erledigen", "to do", "open"):
            ju.transition_issue(parent_key, "analysis", role=role, inject_context=False)
            current_parent_status = "analysis"
        elif current_parent_status != "analysis":
            print(
                f"Error: Cannot submit Stage 1: parent ticket '{parent_key}' is in status '{current_parent_status}'. "
                "Parent must be in 'Zu erledigen' or 'Analysis' (REQ-PRO-109.1).",
                file=sys.stderr,
            )
            sys.exit(1)
    else:
        # Stages 2..5 strictly require parent to be in matching stage (preceding gate already passed)
        if current_parent_status != desired_parent_stage:
            print(
                f"Error: Cannot submit Stage {stage_id}: parent ticket '{parent_key}' is in status '{current_parent_status}', "
                f"expected '{desired_parent_stage}'. Stage transitions cannot skip preceding gates (REQ-PRO-109.1).",
                file=sys.stderr,
            )
            sys.exit(1)

    # Check if sub-task for this stage already exists (prefer latest active; reopen closed if Jira allows; else Bounce N fallback)
    non_closed_matches = []
    closed_matches = []
    for st in subtasks:
        st_summary = st.get("fields", {}).get("summary", "").strip()
        st_status = st.get("fields", {}).get("status", {}).get("name", "").strip().lower()
        if re.search(spec["pattern"], st_summary, re.IGNORECASE):
            if st_status not in CLOSED_SUBTASK_STATUSES:
                non_closed_matches.append((st.get("key"), st_status))
            else:
                closed_matches.append((st.get("key"), st_status))

    existing_subtask_key = None
    existing_subtask_status = None
    if non_closed_matches:
        existing_subtask_key, existing_subtask_status = non_closed_matches[-1]
    elif closed_matches:
        cand_key, cand_status = closed_matches[-1]
        reopen_t = _find_subtask_transition(
            cand_key, REOPEN_TARGET_STATUSES + ("in überprüfung", "in review"), config, role=role
        )
        if reopen_t:
            reopen_url = f"{config['JIRA_URL']}/rest/api/3/issue/{cand_key}/transitions"
            ju.jira_request(reopen_url, method="POST", payload={"transition": {"id": reopen_t["id"]}}, role=role)
            reopen_to = ((reopen_t.get("to") or {}).get("name") or "").strip().lower() or "in bearbeitung"
            print(f"Reopened closed {spec['prefix']} sub-task {cand_key} ({cand_status} -> {reopen_to}).")
            existing_subtask_key = cand_key
            existing_subtask_status = reopen_to

    if existing_subtask_key:
        subtask_key = existing_subtask_key
        print(f"Found existing {spec['prefix']} sub-task {subtask_key} for {parent_key}.")
        ju.update_issue_description(subtask_key, description_text, role=role)
    else:
        if summary_override:
            raw_summary = summary_override
        elif closed_matches:
            comments = parent_fields.get("comment", {}).get("comments", [])
            bounce_num = max(ju.count_final_review_bounces(comments), len(closed_matches), 1)
            prefix_stem = spec["prefix"].rstrip("]")
            raw_summary = f"{prefix_stem} - Bounce {bounce_num}] {parent_summary}"
            print(
                f"Notice: Closed sub-task(s) for {spec['prefix']} have no reopen transition; "
                f"creating bounce sub-task '{prefix_stem} - Bounce {bounce_num}]'."
            )
        else:
            raw_summary = f"{spec['prefix']} {parent_summary}"
        subtask_key = ju.create_subtask(
            parent_key,
            raw_summary,
            description_text,
            role="coordinator",
            add_to_sprint=True
        )
        existing_subtask_status = "zu erledigen"

    # Transition sub-task to in_review (stepping through in_progress if currently in 'zu erledigen')
    if existing_subtask_status in ("zu erledigen", "to do", "open", "reopened"):
        ju.transition_issue(subtask_key, "in_progress", role=role, inject_context=False)
    ju.transition_issue(subtask_key, "in_review", role=role, inject_context=False)
    print(f"SUBTASK_KEY: {subtask_key} ready for {spec['gate']} review.")
    return subtask_key

def get_subtask_summary_and_desc(subtask_key, role="agent2"):
    """Fetches summary, description, and parent key for a subtask."""
    try:
        config = ju.get_config(role=role)
        url = f"{config['JIRA_URL']}/rest/api/2/issue/{subtask_key}?fields=summary,description,parent"
        data = ju.jira_request(url, role=role)
        fields = data.get("fields", {})
        return fields.get("summary", ""), fields.get("description", ""), (fields.get("parent") or {}).get("key")
    except Exception:
        return "", "", None


def get_subtask_start_time(subtask_key, role="agent2"):
    """
    Fetches the subtask creation or start timestamp (REQ-PRO-107.2).
    Returns timezone-aware datetime in UTC or None.
    """
    try:
        config = ju.get_config(role=role)
        url = f"{config['JIRA_URL']}/rest/api/2/issue/{subtask_key}?fields=created"
        data = ju.jira_request(url, role=role)
        created_str = (data.get("fields") or {}).get("created")
        if created_str:
            cleaned = created_str.replace("Z", "+00:00")
            dt = ju.datetime.fromisoformat(cleaned)
            if dt.tzinfo is None:
                dt = dt.replace(tzinfo=timezone.utc)
            return dt
    except (Exception, SystemExit) as _exc:
        _log_swallowed_exception("stage_transitions.get_subtask_start_time:1047", _exc)
    return None

