#!/usr/bin/env python3
import urllib.request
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
from datetime import date, datetime, timedelta, timezone
from urllib.parse import urlencode

_tools_dir = os.path.dirname(os.path.abspath(__file__))
if _tools_dir not in sys.path:
    sys.path.append(_tools_dir)

from sprint_metrics import (
    FINAL_REVIEW_BOUNCE_RE,
    FINAL_REVIEW_ESCALATED_RE,
    FINAL_REVIEW_PASS_RE,
    STAGE_MAP,
    TERMINAL_CLOSED_STATUSES,
    _EXPLICIT_GATE_VERDICT_PASS_RE,
    _EXPLICIT_GATE_VERDICT_REV_RE,
    _strip_md_wrappers,
    calculate_spc_limits,
    classify_comment_actor_role,
    extract_text_from_comment_body,
    format_metrics_markdown,
    identify_gate_number,
    is_ceremony_retro_ticket,
    is_per_schicht_retro_ceremony_ticket,
    is_weekly_retro_ticket,
    load_historical_metrics,
    parse_sprint_gate_metrics,
    parse_subtask_verdict_from_text,
    record_sprint_metrics,
    refresh_human_acceptance_rates,
)

try:
    from verify_requirement_governance import (
        validate_impact_analysis_section,
        has_verified_test_evidence,
        parse_junit_xml_results,
        extract_test_code_tags,
        recalculate_master_index_tables as _gov_recalculate_master_index_tables,
        bump_work_product_header_on_edit,
        verify_ticket_evidence_bundle as _gov_verify_ticket_evidence_bundle,
        revert_verified_specs_for_ticket as _gov_revert_verified_specs_for_ticket,
    )
except ImportError:
    try:
        from tools.verify_requirement_governance import (
            validate_impact_analysis_section,
            has_verified_test_evidence,
            parse_junit_xml_results,
            extract_test_code_tags,
            recalculate_master_index_tables as _gov_recalculate_master_index_tables,
            bump_work_product_header_on_edit,
            verify_ticket_evidence_bundle as _gov_verify_ticket_evidence_bundle,
            revert_verified_specs_for_ticket as _gov_revert_verified_specs_for_ticket,
        )
    except ImportError:
        validate_impact_analysis_section = None
        has_verified_test_evidence = None
        parse_junit_xml_results = None
        extract_test_code_tags = None
        _gov_recalculate_master_index_tables = None
        bump_work_product_header_on_edit = None
        _gov_verify_ticket_evidence_bundle = None
        _gov_revert_verified_specs_for_ticket = None

# Transitions for ATT project
TRANSITIONS = {
    "todo": "11",
    "in_progress": "21",
    "in_review": "31",
    "done": "41"
}

VALID_ROLES = ["agent1", "agent2", "coordinator", "qa"]

ROLE_ACCOUNT_IDS = {
    "agent1": "712020:63ce5f53-e2ba-43f5-9879-edf4a22ff748",
    "agent2": "712020:1b6bc33f-f738-43f1-a4cf-373952d25316",
    "coordinator": "712020:3d1e82c8-2875-4952-a22d-90f428dd604b",
    "qa": os.environ.get("JIRA_QA_ACCOUNT_ID") or "712020:d6e4b85c-4f71-420a-9d90-qa0000000001",
    "human": "712020:9d9c7abd-b9d3-4b45-b2e0-91c432c3ab78",
    "user": "712020:9d9c7abd-b9d3-4b45-b2e0-91c432c3ab78",
    "rainer": "712020:9d9c7abd-b9d3-4b45-b2e0-91c432c3ab78",
}

STORY_POINTS_FIELD = "customfield_10016"
ALLOWED_FIBONACCI_STORY_POINTS = (0, 1, 2, 3, 5, 8, 13, 21)
MAX_DIRECT_ANALYSIS_SP = 5
PO_DECISION_ANALYSIS_SP = 8
DEFAULT_MAX_SP_PER_LANE = 13
DEFAULT_MAX_PROCESS_LANES = 1
DEFAULT_PROCESS_GOVERNANCE_EPICS = frozenset({
    "ATT-232",    # [Epic] Process
    "ATT-10406",  # [Epic] Höchstmaß v3: Pragmatic Tooling Diet & Governance Simplification
    "ATT-6142",   # [Epic] ASPICE CL2
    "ATT-6143",   # [Epic] ASPICE CL3
    "ATT-6144",   # [Epic] ASPICE CL4
    "ATT-6145",   # [Epic] ASPICE CL5
    "ATT-8138",   # [Epic] ASPICE 4.0 Audit Remediation 2026-11
    "ATT-9494",   # [Epic] ASPICE 4.0 Audit Remediation 2026-11-21
    "ATT-9537",   # [Epic] Lean AAA v2
    "ATT-10843",  # [Epic] Höchstmaß MedTech Profile
})
VALID_RISK_TIERS = ("tier-a", "tier-b", "tier-c")
RISK_TIER_RANK = {"tier-a": 3, "tier-b": 2, "tier-c": 1}

CORE_GOVERNANCE_REMINDER = (
    "=== CORE IN-SPRINT GOVERNANCE REMINDER (9 CORE RULES) ===\n"
    "1. Rule 1 (Obey the Rules): Explicit view_file of aspice_governance.md + domain doc at Ticket Start / Post-Compaction; stage SKILL.md injected above.\n"
    "2. Rule 2 (Autonomous Execution): Proceed continuously through Stages 1-5 + Stage 6 Cold Review across sprint tickets without pausing.\n"
    "3. Rule 3 (Human Gate): Agents end at 'Final Review (Human)'; never transition parent tickets to 'Erledigt'.\n"
    "4. Rule 4 (Code Lock Until Gate 3): Run 'jira_util.py check-gate <Impl-Plan-Key>' before any Stage 4 production code edits.\n"
    "5. Rule 5 (Ticket Creation Stops): Creating a backlog/follow-up ticket never triggers implementation.\n"
    "6. Rule 6 (Unattended Escalation): Assign blocked sub-task to 'human' with question comment and continue with next ticket.\n"
    "7. Rule 7 (Zipper Ping-Pong): 2 persistent self subagents per lane/ticket (subagent_pro & subagent_flash) reused via send_message across S1-S5 + Cold S6.\n"
    "8. Rule 8 (One Commit & Hygiene): Use 'submit-stage' (agent1) and 'gate-verdict' (agent2); 1 squashed commit per ticket on sprint/<ID>.\n"
    "9. Rule 9 (Parallel Lanes): Max 3 disjoint lanes (2 active token-budget default per Rule 7.2) in isolated worktrees under flock /tmp/att_build_merge.lock."
)
RISK_TIER_FIELD_ID = "customfield_10206"
RISK_TIER_FIELD_OPTIONS = {
    "tier-a": "Tier A (High Risk)",
    "tier-b": "Tier B (Standard)",
    "tier-c": "Tier C (Low Risk)",
}
RISK_TIER_OPTION_IDS = {
    "10020": "tier-a",
    "10021": "tier-b",
    "10022": "tier-c",
}
TIER_CHANGES_REL_PATH = os.path.join("docs", "engineering", "metrics", "tier_changes.jsonl")
ACCEPTED_RELEASE_STATUSES = frozenset({"erledigt", "done", "closed"})
DEFAULT_ACCEPTANCE_REVERT_WINDOW_DAYS = 14
REJECTION_REWORK_TARGET_STATUSES = frozenset({
    "analysis",
    "implementation",
    "zu erledigen",
    "test spec",
    "implementation plan",
    "abgelehnt",
    "rejected",
})


from _jira.diagnostics import (
    _facade,
    _facade_attr,
    _facade_file,
    _log_swallowed_exception,
    _register_originals,
    active_facade,
    ju,
)

PO_RELEASED_QUEUE_SPRINT_ID = 447
PO_RELEASED_QUEUE_NAME = "Vom PO Freigegeben"
PO_REVIEW_QUEUE_SPRINT_ID = 453
PO_REVIEW_QUEUE_NAME = "Bereit für PO Abnahme"
PO_SYSTEMTEST_QUEUE_SPRINT_ID = 454
PO_SYSTEMTEST_QUEUE_NAME = "Bereit für PO Systemtest"
PROTECTED_PSEUDO_SPRINT_IDS = frozenset({
    PO_RELEASED_QUEUE_SPRINT_ID,
    PO_REVIEW_QUEUE_SPRINT_ID,
    PO_SYSTEMTEST_QUEUE_SPRINT_ID,
})
PROTECTED_PSEUDO_SPRINT_NAMES = frozenset({
    "human review",
    PO_RELEASED_QUEUE_NAME.lower(),
    PO_REVIEW_QUEUE_NAME.lower(),
    PO_SYSTEMTEST_QUEUE_NAME.lower(),
})

DEFAULT_CONFIG_LOCATIONS = [
    os.path.join(os.path.dirname(__file__), "hoechstmass", "hoechstmass_config.json"),
    os.path.join(os.path.dirname(__file__), "hoechstmass_config.json"),
    os.path.join(os.path.dirname(__file__), "..", "tools", "hoechstmass", "hoechstmass_config.json"),
]

def load_hoechstmass_config(custom_path=None):
    paths = [custom_path] if custom_path else DEFAULT_CONFIG_LOCATIONS
    for p in paths:
        if p and os.path.exists(p):
            with open(p, "r", encoding="utf-8") as f:
                return json.load(f)
    return {
        "deployment_type": "cloud",
        "custom_fields": {
            "story_points": "customfield_10016",
            "epic_link": "customfield_10014",
            "sprint": "customfield_10020"
        }
    }

def is_datacenter(config=None, h_config=None):
    """Determines whether active deployment is Jira Data Center (or Server) vs Jira Cloud."""
    if config is None:
        config = get_config()
    env_deploy = config.get("JIRA_DEPLOYMENT") or config.get("JIRA_DEPLOYMENT_TYPE")
    if env_deploy:
        return env_deploy.strip().lower() in ("datacenter", "data_center", "server", "onprem", "on_premise")
    if h_config is None:
        h_config = load_hoechstmass_config()
    cfg_deploy = h_config.get("deployment_type") or h_config.get("deployment")
    if cfg_deploy:
        return str(cfg_deploy).strip().lower() in ("datacenter", "data_center", "server", "onprem", "on_premise")
    return False

def get_epic_link_field(config=None, h_config=None):
    """Resolves Epic Link custom field key for Jira Data Center (defaults to customfield_10014)."""
    if config is None:
        config = get_config()
    env_field = config.get("JIRA_EPIC_LINK_FIELD") or config.get("JIRA_CUSTOMFIELD_EPIC_LINK")
    if env_field:
        return env_field.strip()
    if h_config is None:
        h_config = load_hoechstmass_config()
    custom_fields = h_config.get("custom_fields", {})
    if "epic_link" in custom_fields:
        return custom_fields["epic_link"]
    return "customfield_10014"

def get_search_endpoint(config=None, h_config=None):
    """Returns REST API endpoint for JQL searches based on deployment type."""
    if config is None:
        config = get_config()
    base_url = config.get("JIRA_URL", "").rstrip("/")
    if is_datacenter(config, h_config):
        return f"{base_url}/rest/api/2/search"
    return f"{base_url}/rest/api/3/search/jql"

DEFAULT_HTTP_TIMEOUT_SEC = 30
DEFAULT_UPLOAD_TIMEOUT_SEC = 60


def get_ssl_context(config=None):
    """Constructs SSLContext supporting corporate CA bundles and verification toggles."""
    if config is None:
        config = get_config()
    ca_bundle = config.get("JIRA_CA_BUNDLE") or config.get("ca_bundle")
    ssl_verify = str(config.get("JIRA_SSL_VERIFY", config.get("ssl_verify", "true"))).lower() not in ("false", "0", "no")
    if not ssl_verify:
        print(
            "Warning: TLS certificate verification is disabled (JIRA_SSL_VERIFY=false); "
            "connections are vulnerable to MITM interception.",
            file=sys.stderr,
        )
        ctx = ssl.create_default_context()
        ctx.check_hostname = False
        ctx.verify_mode = ssl.CERT_NONE
        return ctx
    elif ca_bundle and os.path.exists(ca_bundle):
        return ssl.create_default_context(cafile=ca_bundle)
    return None

def resolve_assignee_identifier(role_or_account_id, config=None, h_config=None):
    """Resolves assignee identifier: username for Jira Data Center, accountId for Jira Cloud."""
    if not role_or_account_id:
        return None
    if config is None:
        config = get_config()
    if h_config is None:
        h_config = load_hoechstmass_config()
    role_key = str(role_or_account_id).lower().strip()
    if is_datacenter(config, h_config):
        env_name_key = f"JIRA_{role_key.upper()}_NAME"
        if env_name_key in config and config[env_name_key]:
            return config[env_name_key]
        env_user_key = f"JIRA_{role_key.upper()}_USER"
        if env_user_key in config and config[env_user_key]:
            return config[env_user_key]
        env_acc_key = f"JIRA_{role_key.upper()}_ACCOUNT_ID"
        if env_acc_key in config and config[env_acc_key]:
            return config[env_acc_key]
        roles = h_config.get("roles", {})
        if role_key in roles:
            return roles[role_key]
        return role_or_account_id
    else:
        return get_account_id_for_role(role_or_account_id, config=config)

def get_account_id_for_role(role_or_account_id, config=None, h_config=None):
    if not role_or_account_id:
        return None
    if config is None:
        config = get_config()
    role_key = str(role_or_account_id).lower().strip()
    env_key = f"JIRA_{role_key.upper()}_ACCOUNT_ID"
    if env_key in config and config[env_key]:
        return config[env_key]
    if h_config is not None and "roles" in h_config:
        roles = h_config.get("roles", {})
        if role_key in roles:
            return roles[role_key]
    if role_key in ROLE_ACCOUNT_IDS:
        return ROLE_ACCOUNT_IDS[role_key]
    return role_or_account_id

def assign_issue(issue_key, target_role_or_account_id, role="agent1"):
    config = get_config(role=role)
    if is_datacenter(config):
        username = resolve_assignee_identifier(target_role_or_account_id, config=config)
        if not username:
            print(f"Error: Could not resolve username for '{target_role_or_account_id}'.", file=sys.stderr)
            return
        url = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}/assignee"
        payload = {"name": username}
        target_disp = f"{target_role_or_account_id} ({username})"
    else:
        account_id = get_account_id_for_role(target_role_or_account_id, config=config)
        if not account_id:
            print(f"Error: Could not resolve account ID for '{target_role_or_account_id}'.", file=sys.stderr)
            return
        url = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}/assignee"
        payload = {"accountId": account_id}
        target_disp = f"{target_role_or_account_id} ({account_id})"
    try:
        jira_request(url, method="PUT", payload=payload, role=role)
        print(f"Assigned {issue_key} to {target_disp}.")
    except Exception as e:
        print(f"Warning: Failed to assign {issue_key} to {target_role_or_account_id}: {e}", file=sys.stderr)

def resolve_jira_env_paths(repo_root=None, role=None):
    """Resolve (.env.jira, .env.jira.<role>) in repo_root or primary worktree via --git-common-dir (ATT-10278)."""
    if role:
        role = role.strip().lower()
    base_dir = os.path.abspath(repo_root) if repo_root else os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    base_env = os.path.join(base_dir, ".env.jira")
    role_env = os.path.join(base_dir, f".env.jira.{role}") if role else None
    if os.path.exists(base_env) or (role_env and os.path.exists(role_env)):
        return base_env, role_env
    primary_root = None
    try:
        res = subprocess.run(["git", "-C", base_dir, "rev-parse", "--git-common-dir"], capture_output=True, text=True, timeout=5, check=False)
        common = (res.stdout or "").strip() if res.returncode == 0 else ""
        if common:
            common_abs = os.path.realpath(common if os.path.isabs(common) else os.path.join(base_dir, common))
            cand = os.path.dirname(common_abs)
            if os.path.isdir(cand) and os.path.realpath(cand) != os.path.realpath(base_dir):
                primary_root = cand
    except Exception as _exc:
        _log_swallowed_exception("facade.resolve_jira_env_paths:186", _exc)
    if not primary_root:
        git_dot = os.path.join(base_dir, ".git")
        if os.path.isfile(git_dot):
            try:
                with open(git_dot, "r", encoding="utf-8") as gf:
                    first_line = gf.readline().strip()
                if first_line.lower().startswith("gitdir:"):
                    gd_raw = first_line.split(":", 1)[1].strip()
                    gd = os.path.realpath(gd_raw if os.path.isabs(gd_raw) else os.path.join(base_dir, gd_raw))
                    if os.path.basename(os.path.dirname(gd)) == "worktrees":
                        cand = os.path.dirname(os.path.dirname(os.path.dirname(gd)))
                        if os.path.isdir(cand):
                            primary_root = cand
            except OSError as _exc:
                _log_swallowed_exception("facade.resolve_jira_env_paths:201", _exc)
    if primary_root:
        return os.path.join(primary_root, ".env.jira"), (os.path.join(primary_root, f".env.jira.{role}") if role else None)
    return base_env, role_env

def get_config(role=None, strip_other_roles=True, repo_root=None):
    """Loads Jira configuration with per-role credential isolation (ATT-6147) and worktree fallback (ATT-10278)."""
    if role is None:
        role = os.environ.get("JIRA_ACTOR")
    if role:
        role = role.strip().lower()
    base_env, role_env = resolve_jira_env_paths(repo_root=repo_root, role=role)

    config = {}
    # 1. Load base .env.jira if present (provides shared JIRA_URL, JIRA_PROJECT, etc.)
    if os.path.exists(base_env):
        with open(base_env, "r", encoding="utf-8") as f:
            for line in f:
                if "=" in line and not line.startswith("#"):
                    k, v = line.strip().split("=", 1)
                    config[k.strip()] = v.strip()

    # 2. If role-specific file exists, overlay it
    if role_env and os.path.exists(role_env):
        with open(role_env, "r", encoding="utf-8") as f:
            for line in f:
                if "=" in line and not line.startswith("#"):
                    k, v = line.strip().split("=", 1)
                    config[k.strip()] = v.strip()

    # 3. If role is specified, filter out other roles' credentials to enforce strict isolation
    if strip_other_roles and role in ("agent1", "agent2", "coordinator", "qa"):
        other_roles = {"agent1", "agent2", "coordinator", "qa"} - {role}
        if role == "qa" and not (config.get("JIRA_QA_USER") or config.get("JIRA_QA_TOKEN")):
            other_roles = other_roles - {"agent2"}
        for other in other_roles:
            config.pop(f"JIRA_{other.upper()}_USER", None)
            config.pop(f"JIRA_{other.upper()}_TOKEN", None)
            config.pop(f"JIRA_{other.upper()}_ACCOUNT_ID", None)

    # 4. If neither base_env nor role_env exists and config is empty, report error and exit
    if not config and not os.path.exists(base_env) and not (role_env and os.path.exists(role_env)):
        target = role_env if role else base_env
        print(f"Error: {target} not found.", file=sys.stderr)
        sys.exit(1)

    return config

def load_env_config(custom_path=None, role=None):
    if custom_path:
        config = {}
        if os.path.exists(custom_path):
            with open(custom_path, "r", encoding="utf-8") as f:
                for line in f:
                    if "=" in line and not line.startswith("#"):
                        k, v = line.strip().split("=", 1)
                        config[k.strip()] = v.strip()
            return config
        else:
            print(f"Error: {custom_path} not found.", file=sys.stderr)
            sys.exit(1)
    return get_config(role=role)

def resolve_account(role="agent1", config=None):
    """
    Resolves (username, token) atomically for the given role.
    Under ASPICE SUP.1 role separation, automated roles (agent1, agent2, coordinator)
    must strictly provide their own role credentials; fallback to default human
    credentials (JIRA_USER, JIRA_TOKEN) is prohibited.
    """
    if config is None:
        config = get_config(role=role)

    role_mapping = {
        "agent1": ("JIRA_AGENT1_USER", "JIRA_AGENT1_TOKEN"),
        "agent2": ("JIRA_AGENT2_USER", "JIRA_AGENT2_TOKEN"),
        "coordinator": ("JIRA_COORDINATOR_USER", "JIRA_COORDINATOR_TOKEN"),
        "qa": ("JIRA_QA_USER", "JIRA_QA_TOKEN"),
    }

    if role in role_mapping:
        role_user_key, role_token_key = role_mapping[role]
        role_user = config.get(role_user_key) if role_user_key else None
        role_token = config.get(role_token_key) if role_token_key else None

        # Check if both are present and non-empty
        if role_user and role_token:
            return role_user, role_token

        # In Data Center or when Bearer PAT is enabled, role token alone is sufficient
        auth_type = (config.get("JIRA_AUTH_TYPE") or "").lower()
        if role_token and (is_datacenter(config) or auth_type == "bearer"):
            return role_user or "", role_token

        # Backward compatibility for QA role when JIRA_QA_* is not provisioned in environment
        if role == "qa":
            qa_fallback_user = config.get("JIRA_AGENT2_USER")
            qa_fallback_token = config.get("JIRA_AGENT2_TOKEN")
            if qa_fallback_user and qa_fallback_token:
                return qa_fallback_user, qa_fallback_token
            if qa_fallback_token and (is_datacenter(config) or auth_type == "bearer"):
                return qa_fallback_user or "", qa_fallback_token

        print(f"Error: Missing role-specific credentials for role '{role}'. "
              f"Fallback to human default credentials (JIRA_USER/JIRA_TOKEN) is prohibited under ASPICE SUP.1 role separation.", file=sys.stderr)
        sys.exit(1)

    if role == "human":
        default_user = config.get("JIRA_USER")
        default_token = config.get("JIRA_TOKEN") or config.get("JIRA_API_TOKEN")
        auth_type = (config.get("JIRA_AUTH_TYPE") or "").lower()
        if default_user and default_token:
            return default_user, default_token
        if default_token and (is_datacenter(config) or auth_type == "bearer"):
            return default_user or "", default_token

    print(f"Error: Missing Jira credentials for role '{role}'.", file=sys.stderr)
    sys.exit(1)


def validate_account_separation(config=None):
    """
    Validates technical role separation between agent2 (Reviewer) and qa (QA Auditor) (REQ-PRO-108.2).
    Returns (is_valid: bool, error: str | None).
    """
    if config is None:
        config = get_config()

    agent2_user = config.get("JIRA_AGENT2_USER")
    qa_user = config.get("JIRA_QA_USER")
    agent2_id = config.get("JIRA_AGENT2_ACCOUNT_ID") or ROLE_ACCOUNT_IDS.get("agent2")
    qa_id = config.get("JIRA_QA_ACCOUNT_ID") or ROLE_ACCOUNT_IDS.get("qa")

    if qa_user and agent2_user and qa_user.strip().lower() == agent2_user.strip().lower():
        return False, f"Account separation violation (REQ-PRO-108.2): 'agent2' and 'qa' share identical username '{qa_user}'."

    if qa_id and agent2_id and str(qa_id).strip() == str(agent2_id).strip():
        return False, f"Account separation violation (REQ-PRO-108.2): 'agent2' and 'qa' share identical accountId '{qa_id}'."

    return True, None

def mask_secret(text):
    if not text:
        return ""
    if len(text) <= 6:
        return "***"
    return text[:2] + "***" + text[-2:]

def sanitize_secrets(text, secrets_to_mask=None):
    """Sanitizes sensitive tokens and Basic Auth credentials from text before printing."""
    if not text:
        return ""
    if not isinstance(text, str):
        text = str(text)

    sanitized = text
    if secrets_to_mask:
        for sec in secrets_to_mask:
            if sec and len(sec) > 4:
                sanitized = sanitized.replace(sec, "[MASKED]")

    # Scrub standard JWT / Atlassian tokens pattern
    sanitized = re.sub(r'ATATT3[A-Za-z0-9_\-=]+', '[MASKED]', sanitized)
    # Scrub Basic Auth base64 pattern in Authorization headers
    sanitized = re.sub(r'Basic\s+[A-Za-z0-9+/=]{16,}', 'Basic [MASKED]', sanitized)
    return sanitized

def get_headers(config=None, role="agent1"):
    if config is None:
        config = get_config(role=role)
    user, token = resolve_account(role, config)
    auth_type = (config.get("JIRA_AUTH_TYPE") or "").lower()
    is_dc = is_datacenter(config)
    if auth_type == "bearer" or (is_dc and not user) or (auth_type != "basic" and is_dc and token and not user):
        auth_header = f"Bearer {token}"
    elif auth_type == "bearer":
        auth_header = f"Bearer {token}"
    else:
        auth_str = f"{user}:{token}" if user else f":{token}"
        encoded_auth = base64.b64encode(auth_str.encode("utf-8")).decode("utf-8")
        auth_header = f"Basic {encoded_auth}"
    return {
        "Authorization": auth_header,
        "Accept": "application/json",
        "Content-Type": "application/json"
    }

def get_comment_prefix(role="agent1"):
    prefixes = {
        "agent1": "[Automated comment by AI Agent 1 (Implementer)]\n\n",
        "agent2": "[Automated comment by AI Agent 2 (Auditor)]\n\n",
        "coordinator": "[Automated comment by AI Coordinator]\n\n",
        "qa": "[Automated comment by AI QA Auditor]\n\n",
    }
    return prefixes.get(role, "[Automated comment by AI Agent]\n\n")


def _reject_qa_role_for_non_audit(role, action_name, author=None):
    """Enforce ASPICE SUP.1.BP1: 'qa' role cannot author deliverables or issue Gate 1-6 verdicts."""
    if (role or "").strip().lower() == "qa" or (author or "").strip().lower() == "qa":
        print(
            f"Error: Role 'qa' is strictly reserved for independent SUP.1 QA audits and is prohibited from {action_name} (ATT-9517, SUP.1.BP1).",
            file=sys.stderr,
        )
        sys.exit(1)

def _require_agent2_role(role, action_name):
    """Enforce strict agent2-only role separation for Gate 1-6 verdicts (REQ-PRO-108.1 / ATT-10278)."""
    _reject_qa_role_for_non_audit(role, action_name)
    norm = (role or "").strip().lower()
    if norm != "agent2":
        print(
            f"Error: Role '{norm or 'unset'}' is prohibited from {action_name}; strictly restricted to '--as agent2' (REQ-PRO-108.1 / ATT-10278).",
            file=sys.stderr,
        )
        sys.exit(1)

def parse_role_from_args(args=None):
    """
    Parses active role from CLI arguments (--as <role>), environment variable JIRA_ACTOR,
    or falls back to default 'agent1'.
    Returns (active_role, remaining_args).
    """
    if args is None:
        args = sys.argv[1:]

    role_from_cli = None
    remaining_args = []
    i = 0
    while i < len(args):
        if args[i] == "--as" and i + 1 < len(args):
            role_from_cli = args[i + 1]
            i += 2
        elif args[i].startswith("--as="):
            role_from_cli = args[i].split("=", 1)[1]
            i += 1
        else:
            remaining_args.append(args[i])
            i += 1

    HUMAN_ROLES = {"human", "user", "rainer"}
    env_actor = os.environ.get("JIRA_ACTOR")
    if env_actor:
        if env_actor.lower() in HUMAN_ROLES:
            print("Error: 'human' role cannot be selected via agent CLI or environment variable. "
                  "Human actions must use interactive confirmation or the Jira web UI.", file=sys.stderr)
            sys.exit(1)
        if env_actor not in VALID_ROLES:
            print(f"Error: Invalid role '{env_actor}' in JIRA_ACTOR environment variable. Recognized roles: {', '.join(VALID_ROLES)}", file=sys.stderr)
            sys.exit(1)

    if role_from_cli:
        if role_from_cli.lower() in HUMAN_ROLES:
            print("Error: 'human' role cannot be selected via agent CLI or environment variable. "
                  "Human actions must use interactive confirmation or the Jira web UI.", file=sys.stderr)
            sys.exit(1)
        if role_from_cli not in VALID_ROLES:
            print(f"Error: Invalid role '{role_from_cli}'. Recognized roles: {', '.join(VALID_ROLES)}", file=sys.stderr)
            sys.exit(1)

        # REQ-PRO-108.1: Technical Role Separation - Subagent Identity Binding
        if env_actor and role_from_cli.lower() != env_actor.lower():
            print(
                f"Error: Role mismatch. Subagent bound to '{env_actor}' via JIRA_ACTOR cannot assume role '{role_from_cli}' (REQ-PRO-108.1).",
                file=sys.stderr,
            )
            sys.exit(1)
        return role_from_cli, remaining_args

    if env_actor:
        return env_actor, remaining_args

    return "agent1", remaining_args

get_active_role = parse_role_from_args


def jira_request(url, method="GET", payload=None, is_binary=False, role="agent1", timeout=DEFAULT_HTTP_TIMEOUT_SEC):
    config = get_config(role=role)
    headers = get_headers(config, role=role)
    data = json.dumps(payload).encode("utf-8") if payload else None

    req = urllib.request.Request(url, data=data, method=method)
    for k, v in headers.items():
        req.add_header(k, v)

    user, token = resolve_account(role, config)
    ssl_context = get_ssl_context(config)

    try:
        with urllib.request.urlopen(req, context=ssl_context, timeout=timeout) as response:
            if is_binary:
                return response.read()
            body = response.read().decode("utf-8")
            return json.loads(body) if body else {}
    except Exception as e:
        if hasattr(e, "read"):
            err_body = e.read().decode('utf-8', errors='replace')
            masked_body = sanitize_secrets(err_body, [token])
            print(f"API Error: {masked_body}", file=sys.stderr)
        raise e

def resolve_active_sprint(board_id, role="agent1"):
    config = get_config(role=role)
    sprints = jira_request(f"{config['JIRA_URL']}/rest/agile/1.0/board/{board_id}/sprint?state=active", role=role)["values"]
    if not sprints:
        return None
    dev_sprints = [
        s for s in sprints
        if s.get("name", "").strip().lower() not in PROTECTED_PSEUDO_SPRINT_NAMES
        and s.get("id") not in PROTECTED_PSEUDO_SPRINT_IDS
    ]
    if dev_sprints:
        dev_sprints.sort(key=lambda s: s.get("id", 0), reverse=True)
        return dev_sprints[0]
    return sprints[0]

def list_sprint_issues(role="agent1"):
    config = get_config(role=role)
    # 1. Find the board
    boards = jira_request(f"{config['JIRA_URL']}/rest/agile/1.0/board", role=role)["values"]
    board_id = boards[0]["id"]

    # 2. Find active sprint
    active_sprint = resolve_active_sprint(board_id, role=role)
    if not active_sprint:
        print("No active sprint found.")
        return
    sprint_id = active_sprint["id"]
    print(f"Active Sprint: {active_sprint['name']}")

    # 3. Get issues (paginated)
    issues = fetch_all_sprint_issues(config['JIRA_URL'], sprint_id, f"summary,status,issuetype,fixVersions,{STORY_POINTS_FIELD}", role=role)
    total_sp = 0.0
    unestimated = 0
    for i in issues:
        itype = i['fields']['issuetype']['name']
        fvs = [v.get('name', '') for v in i['fields'].get('fixVersions', [])]
        fv_str = f" [FixVersion: {', '.join(fvs)}]" if fvs else " [No FixVersion!]"
        sp = i['fields'].get(STORY_POINTS_FIELD)
        if sp is not None:
            try:
                sp_float = float(sp)
                sp_disp = int(sp_float) if sp_float.is_integer() else sp_float
                sp_str = f" [{sp_disp} SP]"
                total_sp += sp_float
            except (ValueError, TypeError):
                sp_str = f" [{sp} SP]"
        else:
            sp_str = " [No SP]"
            unestimated += 1
        print(f"{i['key']}: [{itype}]{sp_str} {i['fields']['summary']} [{i['fields']['status']['name']}]{fv_str}")

    total_disp = int(total_sp) if total_sp.is_integer() else total_sp
    print(f"\nSprint Total: {len(issues)} issues, {total_disp} Story Points ({unestimated} unestimated)")

def set_story_points(issue_key, points, role="agent1"):
    config = get_config(role=role)
    val, target_disp = validate_story_points(points)

    url = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}"
    payload = {"fields": {STORY_POINTS_FIELD: val}}
    jira_request(url, method="PUT", payload=payload, role=role)
    print(f"Updated story points for {issue_key} to {target_disp}.")

def show_issue(issue_key, role="agent1"):
    config = get_config(role=role)
    url = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}?fields=summary,description,comment,attachment,parent,issuetype,status,subtasks,fixVersions,assignee,priority,labels,{STORY_POINTS_FIELD},{RISK_TIER_FIELD_ID}"
    issue = jira_request(url, role=role)

    itype = issue['fields']['issuetype']['name']
    status = issue['fields'].get('status', {}).get('name', 'Unknown')
    print(f"h1. {issue['key']}: [{itype}] {issue['fields']['summary']}")
    print(f"\n*Status*: {status}")

    assignee = issue['fields'].get('assignee')
    assignee_name = (assignee.get('displayName') or assignee.get('name') or 'Unassigned') if assignee else 'Unassigned'
    print(f"\n*Assignee*: {assignee_name}")

    priority = issue['fields'].get('priority')
    priority_name = priority.get('name', 'None') if priority else 'None'
    print(f"\n*Priority*: {priority_name}")

    sp = issue['fields'].get(STORY_POINTS_FIELD)
    if sp is not None:
        try:
            sp_float = float(sp)
            sp_disp = int(sp_float) if sp_float.is_integer() else sp_float
            print(f"\n*Story Points*: {sp_disp} SP")
        except (ValueError, TypeError):
            print(f"\n*Story Points*: {sp} SP")
    else:
        print("\n*Story Points*: None")

    labels = issue['fields'].get('labels', [])
    if labels:
        print(f"\n*Labels*: {', '.join(labels)}")

    risk_tier, risk_tier_source = extract_risk_tier_with_source(issue['fields'])
    if risk_tier and risk_tier_source == RISK_TIER_FIELD_ID:
        print(f"\n*Risk Tier*: {risk_tier} ({RISK_TIER_FIELD_ID})")
    elif risk_tier:
        print(f"\n*Risk Tier*: {risk_tier} (fallback: {risk_tier_source})")
    else:
        print("\n*Risk Tier*: None")

    # Fix Version / Lösungsversion (REQ-PRO-097.3 / Rule 8.3)
    fix_versions = issue['fields'].get('fixVersions', [])
    if fix_versions:
        fv_names = ", ".join([v.get('name', '') for v in fix_versions])
        print(f"\n*Lösungsversion (Fix Version/s)*: {fv_names}")
    else:
        # Check if this is a subtask
        is_subtask = itype.lower() in ("sub-task", "subtask") or issue['fields'].get('issuetype', {}).get('subtask', False)
        if is_subtask:
            parent_fv = None
            if issue['fields'].get('parent'):
                parent_key = issue['fields']['parent']['key']
                parent_url = f"{config['JIRA_URL']}/rest/api/2/issue/{parent_key}?fields=fixVersions"
                try:
                    parent_res = jira_request(parent_url, role=role)
                    pfvs = parent_res.get('fields', {}).get('fixVersions', [])
                    if pfvs:
                        parent_fv = ", ".join([v.get('name', '') for v in pfvs])
                except Exception as _exc:
                    _log_swallowed_exception("facade.show_issue:626", _exc)
            if parent_fv:
                print(f"\n*Lösungsversion (Fix Version/s)*: None on subtask (Inherited from Parent: {parent_fv})")
            else:
                print(f"\n*Lösungsversion (Fix Version/s)*: None on subtask (per Core Rule 8.3)")
        else:
            # For parent tickets, only non-ceremony completed issues without FixVersion trigger warning
            is_terminal = status.lower() in ("erledigt", "done", "closed", "abgeschlossen")
            is_ceremony = is_ceremony_retro_ticket(issue) or ("ceremony" in {str(l).strip().lower() for l in (labels or [])})
            if is_terminal and is_ceremony:
                print(f"\n*Lösungsversion (Fix Version/s)*: None (Exempt: Ceremony ticket)")
            elif is_terminal:
                print(f"\n*Lösungsversion (Fix Version/s)*: None (WARNING: Mandatory field missing on completed issue!)")
            else:
                print(f"\n*Lösungsversion (Fix Version/s)*: None (In-Sprint / Set upon completion per Rule 8.3)")

    # Epic/Parent context
    parent = issue['fields'].get('parent')
    if parent:
        parent_key = parent['key']
        parent_summary = parent['fields']['summary']
        parent_type = parent['fields']['issuetype']['name']
        print(f"\n*Parent ({parent_type})*: {parent_key}: {parent_summary}")

        # If parent is an Epic, fetch its description for more context
        if parent_type == "Epic":
            epic_url = f"{config['JIRA_URL']}/rest/api/2/issue/{parent_key}?fields=description"
            epic = jira_request(epic_url, role=role)
            epic_desc = epic['fields'].get('description', 'No description')
            print(f"\n*Epic Description*:\n{epic_desc}")

    print("\n*Sub-tasks*:")
    subtasks = issue['fields'].get('subtasks', [])
    if not subtasks:
        print("None")
    for st in subtasks:
        st_key = st.get('key')
        st_summary = st.get('fields', {}).get('summary', '')
        st_status = st.get('fields', {}).get('status', {}).get('name', 'Unknown')
        print(f"* {st_key}: {st_summary} [{st_status}]")

    desc = issue['fields'].get('description') or 'No description'
    print(f"\n*Description*:\n{desc}")

    print("\n*Attachments*:")
    attachments = issue['fields'].get('attachment', [])
    if not attachments:
        print("None")
    for a in attachments:
        print(f"* {a['filename']} ({a['size']} bytes) - ID: {a['id']} - URL: {a['content']}")

    print("\n*Comments*:")
    comments = issue['fields'].get('comment', {}).get('comments', [])
    if not comments:
        print("None")
    for c in comments:
        print(f"--- {c['author']['displayName']} ({c['created']}) ---\n{c['body']}\n")

def list_versions(role="agent1"):
    config = get_config(role=role)
    url = f"{config['JIRA_URL']}/rest/api/2/project/ATT/versions"
    versions = jira_request(url, role=role)
    print("Project ATT Versions (Lösungsversionen):")
    for v in versions:
        status = "RELEASED" if v.get("released") else ("ARCHIVED" if v.get("archived") else "ACTIVE/UNRELEASED")
        print(f"- {v.get('name')} (id: {v.get('id')}) [{status}]")

def set_fix_version(issue_key, version_name, role="agent1", comment=None, require_comment=False):
    config = get_config(role=role)
    if version_name.lower() in ("none", "clear", "remove", "null", ""):
        url = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}"
        payload = {
            "fields": {
                "fixVersions": []
            }
        }
        jira_request(url, method="PUT", payload=payload, role=role)
        print(f"Lösungsversion (Fix Version) cleared on {issue_key}.")
        return

    clean_comment = (comment or "").strip()
    if require_comment and not clean_comment:
        print(
            f"Error: Setting Lösungsversion (Fix Version) '{version_name}' on {issue_key} requires the PO review comment (Rule 3.1).\n"
            f"Pass --comment \"<PO feedback & verdict>\" (or a 3rd positional comment argument) so the PO's review comment is recorded atomically.\n"
            f"(Pass --no-comment ONLY for non-review batch release tagging.)",
            file=sys.stderr,
        )
        sys.exit(1)

    # Validate against project ATT versions
    url_versions = f"{config['JIRA_URL']}/rest/api/2/project/ATT/versions"
    versions = jira_request(url_versions, role=role)
    valid_names = [v.get('name') for v in versions]
    if version_name not in valid_names:
        active_versions = [v.get('name') for v in versions if not v.get('released') and not v.get('archived')]
        print(f"Error: Version '{version_name}' not found in project ATT.", file=sys.stderr)
        print(f"Available active unreleased versions: {', '.join(active_versions)}", file=sys.stderr)
        sys.exit(1)

    # Governance Mandates (Rule 6 & Rule 19)
    url_issue = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}?fields=status,issuetype"
    issue_data = jira_request(url_issue, role=role)
    if issue_data.get('fields', {}).get('issuetype', {}).get('subtask', False):
        print(f"Error: Sub-tasks must not get a solution ('Lösungsversion') assigned! (Rule 6)", file=sys.stderr)
        sys.exit(1)

    status_name = issue_data.get('fields', {}).get('status', {}).get('name', '')
    if role in ("agent1", "agent2"):
        print(f"Error: Subagents ({role}) must never set Fix Version ('Lösungsversion') on {issue_key}! Fix Version is set exclusively by the Coordinator/Human upon review acceptance in Ceremony 2 (Rule 19 / Rule 76).", file=sys.stderr)
        sys.exit(1)
    allowed_statuses = {"Final Review (Human)", "Erledigt", "Done", "Closed"}
    if status_name not in allowed_statuses:
        print(f"Error: Premature Fix Version assignment blocked on {issue_key}! Status is '{status_name}' (must be in {sorted(allowed_statuses)}). Mandate: 'Add version when ticket is finished, not when started' (Rule 19 / Rule 76).", file=sys.stderr)
        sys.exit(1)

    url = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}"
    payload = {
        "fields": {
            "fixVersions": [{"name": version_name}]
        }
    }
    jira_request(url, method="PUT", payload=payload, role=role)
    print(f"Lösungsversion (Fix Version) '{version_name}' successfully set on {issue_key}.")
    if clean_comment:
        if clean_comment.lower().startswith("po review"):
            formatted_comment = clean_comment
        else:
            import datetime as _dt
            today_s = _dt.date.today().isoformat()
            formatted_comment = f"PO Review ({today_s}, FixVersion {version_name}): {clean_comment}"
        add_comment(issue_key, formatted_comment, role=role)


def print_status(issue_key, role="agent1"):
    config = get_config(role=role)
    url = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}?fields=status"
    issue = jira_request(url, role=role)
    status = issue['fields'].get('status', {}).get('name', 'Unknown')
    print(f"{issue_key} status: {status}")
    return status

def check_gate(issue_key, role="agent1"):
    """
    REQ-PRO-109.3 / ATT-8154 / Core Rule 4:
    Verifies that issue_key is an authentic [Impl-Plan] subtask (Gate 3) in status 'Erledigt'.
    Rejects non-subtasks or subtasks of different stages to prevent gate bypass.
    """
    config = get_config(role=role)
    url = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}?fields=status,summary,issuetype,parent"
    issue = jira_request(url, role=role)
    fields = issue.get("fields", {})

    is_subtask = fields.get("issuetype", {}).get("subtask", False)
    if not is_subtask:
        print(
            f"Error: Gate check rejected for '{issue_key}'. Issue is not a sub-task (must be an [Impl-Plan] subtask) (REQ-PRO-109.3).",
            file=sys.stderr,
        )
        sys.exit(1)

    summary = fields.get("summary", "")
    if not re.search(STAGE_SPECS["3"]["pattern"], summary.strip(), re.IGNORECASE):
        print(
            f"Error: Gate check rejected for '{issue_key}'. Subtask summary '{summary}' does not match [Impl-Plan] (Stage 3) (REQ-PRO-109.3).",
            file=sys.stderr,
        )
        sys.exit(1)

    status = fields.get("status", {}).get("name", "Unknown")
    if status == "Erledigt":
        print(f"GATE_PASSED: {issue_key} is Erledigt")
        return True
    else:
        print(f"GATE_BLOCKED: {issue_key} is in status '{status}' (Expected: Erledigt)")
        sys.exit(1)

def download_attachment(url, filename, role="agent1"):
    print(f"Downloading {filename}...")
    content = jira_request(url, is_binary=True, role=role)

    os.makedirs("docs/attachments", exist_ok=True)
    path = os.path.join("docs/attachments", filename)
    with open(path, "wb") as f:
        f.write(content)
    print(f"Saved to {path}")

def download_all_attachments(issue_key, role="agent1"):
    config = get_config(role=role)
    url = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}?fields=attachment"
    issue = jira_request(url, role=role)
    attachments = issue['fields'].get('attachment', [])
    if not attachments:
        print(f"No attachments found for {issue_key}.")
        return

    print(f"Found {len(attachments)} attachments for {issue_key}.")
    for a in attachments:
        download_attachment(a['content'], a['filename'], role=role)

def replace_attachment(issue_key, file_path, role="coordinator"):
    """Replace any existing attachment on issue_key with the same basename before uploading."""
    filename = os.path.basename(file_path)
    config = get_config(role=role)
    base = config["JIRA_URL"].rstrip("/")
    try:
        issue = jira_request(f"{base}/rest/api/2/issue/{issue_key}?fields=attachment", role=role)
        for att in ((issue.get("fields") or {}).get("attachment") or []):
            if att.get("filename") == filename and att.get("id"):
                try:
                    jira_request(f"{base}/rest/api/2/attachment/{att['id']}", method="DELETE", role=role)
                except Exception as exc:
                    print(f"Warning: Could not delete prior attachment {att['id']} ({filename}) on {issue_key}: {exc}", file=sys.stderr)
    except Exception as exc:
        print(f"Warning: Could not inspect prior attachments on {issue_key}: {exc}", file=sys.stderr)
    upload_attachment(issue_key, file_path, role=role, exit_on_error=False)


def upload_attachment(issue_key, file_path, role="agent1", exit_on_error=True, timeout=DEFAULT_UPLOAD_TIMEOUT_SEC):
    if not os.path.exists(file_path):
        msg = f"Error: File '{file_path}' not found."
        print(msg, file=sys.stderr)
        if exit_on_error:
            sys.exit(1)
        raise FileNotFoundError(msg)
    config = get_config(role=role)
    _, token = resolve_account(role, config)
    auth_header = get_headers(config, role=role)["Authorization"]
    raw_filename = os.path.basename(file_path)
    filename = re.sub(r'[\r\n"\\]+', "_", raw_filename)
    url = f"{config['JIRA_URL']}/rest/api/2/issue/{issue_key}/attachments"

    import uuid
    import mimetypes
    boundary = f"----FormBoundary{uuid.uuid4().hex}"
    content_type = mimetypes.guess_type(file_path)[0] or "application/octet-stream"

    with open(file_path, "rb") as f:
        file_bytes = f.read()

    body = bytearray()
    body.extend(f"--{boundary}\r\n".encode("utf-8"))
    body.extend(f'Content-Disposition: form-data; name="file"; filename="{filename}"\r\n'.encode("utf-8"))
    body.extend(f"Content-Type: {content_type}\r\n\r\n".encode("utf-8"))
    body.extend(file_bytes)
    body.extend(f"\r\n--{boundary}--\r\n".encode("utf-8"))

    req = urllib.request.Request(url, data=body, method="POST")
    req.add_header("Authorization", auth_header)
    req.add_header("X-Atlassian-Token", "no-check")
    req.add_header("Content-Type", f"multipart/form-data; boundary={boundary}")

    ssl_context = get_ssl_context(config)
    try:
        with urllib.request.urlopen(req, context=ssl_context, timeout=timeout) as resp:
            print(f"Uploaded {filename} to {issue_key} successfully.")
    except Exception as e:
        safe_err = sanitize_secrets(str(e), [token])
        print(f"Error uploading attachment: {safe_err}", file=sys.stderr)
        if exit_on_error:
            sys.exit(1)
        raise RuntimeError(f"Error uploading attachment '{filename}' to {issue_key}: {safe_err}") from None

PARENT_STAGE_ORDER = [
    "zu erledigen",
    "analysis",
    "test spec",
    "implementation plan",
    "implementation",
    "test",
    "final review (agent)",
    "final review (human)"
]

STAGE_SPECS = {
    "1": {
        "prefix": "[Analysis]",
        "pattern": r'^\[analysis(?:\s*-\s*bounce\s*\d+)?\]',
        "parent_stage": "analysis",
        "skill_dir": "stage1-analysis",
        "gate": "Gate 1 (flash)"
    },
    "2": {
        "prefix": "[Req & Test Spec]",
        "pattern": r'^\[(req\s*&\s*test\s*spec|req/test\s*spec|test-spec|test\s*spec|specification|spec)(?:\s*-\s*bounce\s*\d+)?\]',
        "parent_stage": "test spec",
        "skill_dir": "stage2-req-test-spec",
        "gate": "Gate 2 (pro)"
    },
    "3": {
        "prefix": "[Impl-Plan]",
        "pattern": r'^\[(impl-plan|impl\s*plan|implementation\s*plan|design|plan)(?:\s*-\s*bounce\s*\d+)?\]',
        "parent_stage": "implementation plan",
        "skill_dir": "stage3-impl-plan",
        "gate": "Gate 3 (flash)"
    },
    "4": {
        "prefix": "[Implementation]",
        "pattern": r'^\[(implementation|impl)(?:\s*-\s*bounce\s*\d+)?\]',
        "parent_stage": "implementation",
        "skill_dir": "stage4-implementation",
        "gate": "Gate 4 (pro)"
    },
    "5": {
        "prefix": "[Test]",
        "pattern": r'^\[(test|verification)(?:\s*-\s*bounce\s*\d+)?\]',
        "parent_stage": "test",
        "skill_dir": "stage5-verification",
        "gate": "Gate 5 (pro)"
    },
}


MAX_STAGE6_BOUNCES = 5
STAGE6_OUTAGE_PROBE_STALL_MINUTES = 3
STAGE6_OUTAGE_STALL_THRESHOLD_SECONDS = STAGE6_OUTAGE_PROBE_STALL_MINUTES * 60
STAGE6_CIRCUIT_BREAKER_WINDOW_MINUTES = 60
ALLOWED_STAGE6_VENDORS = ("anthropic", "google")
ALLOWED_STAGE6_FALLBACK_REASONS = ("claude_quota_exhausted", "anthropic_upstream_outage")
CANONICAL_STAGE6_MODELS = {
    "anthropic": frozenset({"claude-sonnet-5-5-high", "claude-opus-5-5-high"}),
    "google": frozenset({
        "gemini-4-hydrogen-tiered-high", "gemini-helium-tiered-xhigh",
        "gemini-4-neon-high", "gemini-4-flash", "gemini-4-pro", "gemini-4-carbon",
    }),
}
KNOWN_PLAN_MODEL_METADATA = {
    "MODEL_PLACEHOLDER_M402": {"vendor": "anthropic", "model": "claude-opus-5-5-high"},
    "MODEL_PLACEHOLDER_M405": {"vendor": "anthropic", "model": "claude-sonnet-5-5-high"},
    "MODEL_PLACEHOLDER_M532": {"vendor": "google", "model": "gemini-4-neon-high"},
    "MODEL_PLACEHOLDER_M530": {"vendor": "google", "model": "gemini-4-flash"},
    "MODEL_PLACEHOLDER_M562": {"vendor": "google", "model": "gemini-helium-tiered-xhigh"},
}
KNOWN_STAGE6_PLAN_MODEL_VENDORS = {
    k: v["vendor"] for k, v in KNOWN_PLAN_MODEL_METADATA.items()
}
STAGE6_PROBE_UUID_RE = re.compile(
    r"(?<![0-9a-f])([0-9a-f]{8})-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(?![0-9a-f])",
    re.IGNORECASE,
)
STAGE6_PROBE_TRUNCATED_UUID_RE = re.compile(
    r"(?<![0-9a-f])([0-9a-f]{8})-[0-9a-f]{4}-[0-9a-f]{4}-(?:[0-9a-f]{4}-[0-9a-f]{1,12}|[0-9a-f]{1,4})(?![0-9a-f])",
    re.IGNORECASE,
)
STAGE6_PROBE_CONV_TOKEN_RE = re.compile(
    r"(?:^|[^a-z0-9])(?:conv|probes?)[_=:-]([0-9a-f]{8,})(?![0-9a-f])",
    re.IGNORECASE,
)
STAGE6_PROBE_CONTEXT_TOKEN_RE = re.compile(
    r"(?:^|[^a-z0-9])(?:m40[25]|step0)[_=:-]([0-9a-f]{8})(?![0-9a-f])"
    r"|(?:^|[^0-9a-f])([0-9a-f]{8})_stalled(?![a-z0-9])",
    re.IGNORECASE,
)
FINAL_REVIEW_BOUNCE_RE = re.compile(
    r"(?:\[FINAL REVIEW \(AGENT\)\s*[—\-]+\s*BOUNCE\s+(\d+)/(?:3|5)\]|Final Review \(Agent\)\s*BOUNCE\s*\(?(\d+)/(?:3|5)\)?)",
    re.IGNORECASE,
)
FINAL_REVIEW_PASS_TAG = "[FINAL REVIEW (AGENT) — PASS]"
FINAL_REVIEW_ESCALATED_TAG = f"[FINAL REVIEW (AGENT) — ESCALATED AFTER {MAX_STAGE6_BOUNCES} BOUNCES]"



_register_originals(globals())
from _jira import risk_tier as _jira_risk_tier
from _jira import stage_transitions as _jira_stage_transitions
from _jira import reservations as _jira_reservations
from _jira import stage_gates as _jira_stage_gates
from _jira import issues_and_releases as _jira_issues_and_releases
from _jira import sprint_packing as _jira_sprint_packing
from _jira import weekly_retro as _jira_weekly_retro
from _jira import weekly_reviews as _jira_weekly_reviews
from _jira import weekly_pillars_tail as _jira_weekly_pillars_tail
from _jira import metrics_and_evidence as _jira_metrics_and_evidence
from _jira import qa_audit as _jira_qa_audit
from _jira import cli as _jira_cli
from _jira.risk_tier import (
    _parse_risk_tier_token,
    _resolve_tier_changes_log_path,
    append_tier_change_audit_record,
    backfill_risk_tier_field,
    extract_risk_tier,
    extract_risk_tier_from_field,
    extract_risk_tier_from_labels,
    extract_risk_tier_with_source,
    format_risk_tier_field_value,
    get_issue_risk_tier,
    normalize_risk_tier,
    read_tier_change_audit_log,
    set_risk_tier,
    validate_story_points,
)
from _jira.stage_transitions import (
    CLOSED_SUBTASK_STATUSES,
    REOPEN_TARGET_STATUSES,
    STAGE_ALIASES,
    STAGE_TO_SKILL_DIR,
    _find_subtask_transition,
    auto_verify_living_docs_on_stage5,
    cmd_move,
    get_subtask_start_time,
    get_subtask_summary_and_desc,
    inject_stage_context,
    recalculate_master_index_tables,
    resolve_desired_parent_stage_for_subtask,
    submit_stage,
    submit_tier_c,
    sync_parent_stage_on_subtask_done,
    transition_issue,
)
from _jira.reservations import (
    ID_RESERVATION_LOCK_FILE,
    get_max_allocated_id,
    id_reservation_lock,
    list_reservations,
    load_reservation_ledger,
    purge_expired_reservations,
    release_id,
    reserve_id,
    resolve_shared_ledger_path,
    save_reservation_ledger,
)
from _jira.stage_gates import (
    ACTOR_PROVENANCE_LINE_RE,
    KNOWN_STAGE6_PROVENANCE_KEYS,
    STAGE6_PROVENANCE_KEY_BOUNDARY_RE,
    STAGE6_PROVENANCE_LINE_RE,
    _CLI_FLAG_TOKEN_RE,
    _SHELL_SUBSTITUTION_CORRUPTION_PATTERNS,
    _resolve_transcript_model,
    _resolve_utc_timestamp_arg,
    get_actor_provenance,
    resolve_text_input,
)
from _jira.issues_and_releases import (
    BUG_RESOLUTION_STATES,
    FIX_VERIFICATION_EVIDENCE_RE,
    ISSUE_TYPE_ALIASES,
    NON_FIX_RESOLUTION_LABELS,
    VALID_SEVERITIES,
    _auto_revert_verified_specs,
    _extract_comment_body_text,
    _is_bare_retro_summary,
    _is_bug_issue,
    _maybe_auto_revert_on_followup_bug,
    _parse_jira_timestamp_utc,
    _split_priority_and_process_escape_core,
    _verify_bug_ready_for_human_review,
    add_comment,
    add_to_active_sprint,
    check_release_acceptance,
    close_epic,
    create_issue,
    create_process_escape_bug,
    create_subtask,
    ensure_retro_ticket,
    extract_commit_ticket_keys,
    fetch_all_sprint_issues,
    link_issues,
    list_epics,
    paged_jql_search,
    rank_at_top_of_backlog,
    resolve_bug,
    resolve_issuetype_id,
    resolve_latest_release_tag,
    resolve_valid_epic_key,
    sanitize_issue_summary,
    search_issues,
    set_parent,
    update_comment,
    update_issue_description,
    update_issue_summary,
)
from _jira.sprint_packing import (
    RESOLVED_BLOCKER_LINK_STATUSES,
    RESOLVED_DEPENDENCY_STATUSES,
    TERMINAL_LANE_STATUSES,
    _DEP_HEADER_START_RE,
    _DEP_INLINE_RE,
    _DEP_KEY_RE,
    _DEP_LIST_ITEM_RE,
    _DEP_SECTION_HEADING_RE,
    _SCHICHT_DATE_RE,
    _check_candidate_upstream_blockers,
    _extract_description_lines_for_dependencies,
    _has_unresolved_blocks_link,
    _is_human_assigned,
    _is_po_queue_sprint,
    _normalize_process_epic_set,
    _wait_for_sprint_issues_visible,
    add_label,
    archive_po_acceptance,
    carryover_wip_to_sprint,
    defer_to_systemtest_queue,
    extract_upstream_dependencies,
    get_active_sprint_lane_occupancy,
    move_issues_to_sprint_guarded,
    pack_sprint_from_po_queue,
    return_unstarted_to_po_queue,
    route_to_po_action_queue,
    select_greedy_bin_pack_tickets,
    swap_future_sprint_keep_po_queue_last,
)
from _jira.weekly_retro import (
    MIN_RETRO_ROLLUP_BODY_CHARS,
    _ISO_WEEK_TOKEN_RE,
    _NON_COORDINATOR_DISP_RE,
    _RETRO_PLACEHOLDER_RE,
    _WEEKLY_RETRO_SUMMARY_PREFIX_RE,
    _adf_body_to_lines,
    _build_weekly_po_session_runbook,
    _extract_sprint_name_from_retro_issue,
    _fetch_all_issue_comments,
    _find_open_weekly_retro_issue,
    _has_substantive_section_body,
    _is_coordinator_comment,
    _summary_matches_iso_week,
    _validate_retro_rollup_comment,
    _weekly_rollup_already_posted,
    close_retro_ticket,
    ensure_prior_week_method_scorecard_recorded,
    ensure_weekly_retro_ticket,
    extract_retro_highlights_markdown,
    find_weekly_rollup_comment,
    format_schicht_handoff_comment,
    format_weekly_metrics_rollup,
    post_metrics_rollup_to_weekly_retro,
    post_schicht_handoff,
    post_weekly_retro_rollup,
    resolve_target_iso_week,
    resolve_weekly_retro_ticket_for_post,
    sync_weekly_method_scorecard,
)
from _jira.weekly_reviews import (
    ALLOWED_POST_HOC_CLAUDE_PLAN_MODELS,
    _POST_HOC_QUEUE_STATUS_TOKEN_RE,
    _default_post_hoc_rereview_queue_path,
    _has_new_develop_commits_since,
    _parse_review_date_for_sort,
    _parse_weekly_test_evidence_timestamp,
    _review_domain_slug,
    _sanitize_rereview_md_cell,
    _summary_matches_review_domain,
    build_code_review_ticket_payload,
    ensure_claude_completion_review_tickets,
    ensure_weekly_aspice_audit_ticket,
    ensure_weekly_emulator_sweep_ticket,
    ensure_weekly_full_test_suite_ticket,
    ensure_weekly_review_ticket,
    find_existing_code_review_report,
    get_incomplete_claude_review_subsystems,
    get_next_post_hoc_rereview_items,
    get_next_review_subsystem,
    get_next_review_subsystem_entry,
    is_claude_completion_eligible_status,
    is_weekly_aspice_audit_overdue,
    is_weekly_emulator_sweep_overdue,
    is_weekly_full_test_suite_overdue,
    is_weekly_review_overdue,
    parse_coverage_matrix_paths,
    parse_coverage_matrix_rows,
    parse_post_hoc_rereview_queue_rows,
    record_post_hoc_rereview_completion,
)
from _jira.weekly_pillars_tail import (
    DEFAULT_JIRA_URL,
    DEFAULT_WEEKLY_REDDIT_SUBREDDITS,
    WEEKLY_QA_EXPECTED_ISSUE_TYPES,
    WEEKLY_QA_POOL_ISSUETYPE_IDS,
    WEEKLY_QA_SAMPLE_ALGORITHM,
    WEEKLY_QA_STRATA_ORDER,
    _BETA_BUMP_COMMIT_RE,
    _WEEKLY_PO_SESSION_SUMMARY_RE,
    _WEEKLY_REDDIT_SCAN_SUMMARY_RE,
    _build_weekly_qa_pool_jql,
    _compute_weekly_qa_issue_type_counts,
    _extract_sprint_iso_week,
    _extract_weekly_qa_ticket_tier,
    _fetch_po_review_followup_types,
    _find_missing_weekly_qa_issue_types,
    _get_active_sprint_iso_weeks,
    _get_latest_beta_tag_info,
    _has_substantive_commits_since_tag,
    _issue_in_sprint_id,
    _parse_iso_week_tuple,
    _parse_weekly_qa_sample_timestamp,
    _parse_weekly_reddit_scan_timestamp,
    _resolve_strict_iso_week,
    _resolve_weekly_reddit_subreddits,
    _weekly_qa_ticket_issuetype,
    _weekly_qa_ticket_issuetype_label,
    _weekly_qa_ticket_sort_key,
    _weekly_qa_ticket_summary,
    build_weekly_qa_sample_description,
    draw_weekly_qa_sample,
    ensure_weekly_play_store_beta_ticket,
    ensure_weekly_po_session_ticket,
    ensure_weekly_qa_sample_ticket,
    ensure_weekly_reddit_scan_ticket,
    ensure_weekly_release_dossier_refresh_ticket,
    ensure_weekly_reviews,
    is_weekly_play_store_beta_overdue,
    is_weekly_po_session_overdue,
    is_weekly_qa_sample_overdue,
    is_weekly_reddit_scan_overdue,
    select_stratified_weekly_qa_sample,
)
from _jira.metrics_and_evidence import (
    _build_sprint_issue_fetcher,
    _check_git_repo_head_state,
    _load_sibling_baseline_manager,
    _load_sibling_generate_test_evidence,
    backfill_week_process_metrics,
    cmd_sprint_metrics,
    collect_sprint_metrics_for_id,
    export_gates,
    export_test_evidence,
    extract_sprint_gate_records,
    format_gate_records_markdown,
    get_jira_browse_base_url,
    resolve_sprint_object,
    verify_po_approval_changelog,
)
from _jira.qa_audit import (
    ALLOWED_QA_VENDORS,
    ALLOWED_REVIEW_VERDICTS,
    _AI_PLACEHOLDER_TOKENS,
    _AUTO_ESC_COMMENT_RE,
    _AUTO_ESC_PROVENANCE_TOKENS,
    _CONCRETE_REQ_ID_RE,
    _CONTROL_PLANE_CANONICAL_PATHS,
    _HUMAN_REVIEW_TOKENS,
    _QA_CLOSED_SUBTASK_STATUSES,
    _WILDCARD_REQ_RE,
    _classify_qa_verdict_actor,
    _classify_review_actor,
    _evaluate_qa_role_separation,
    _extract_found_gates,
    _format_qa_tier_deliverable_and_gate_lines,
    _has_subtask_pass,
    _is_qa_verdict_comment,
    _is_sup9_non_code_resolution,
    extract_concrete_req_ids,
    extract_text_from_description,
    format_qa_audit_markdown,
    format_review_markdown,
    parse_qa_audit_cli_args,
    qa_audit,
    record_review,
    resolve_qa_audit_provenance,
)
from _jira.cli import (
    USAGE_TEXT,
    _parse_cli_opts,
    _parse_pack_sprint_cli_args,
    _run_draw_weekly_qa_sample_cli,
    main,
)

# Facade delegation wrappers preserving AST verdict spans in tools/jira_util.py (ATT-10509 / TST-PRO-185.2).
def _die_stage6(*args, **kwargs):
    """Delegates `_die_stage6` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates._die_stage6(*args, **kwargs)

def _enforce_auto_gate_before_stage6(*args, **kwargs):
    """Delegates `_enforce_auto_gate_before_stage6` to `tools/_jira/stage_transitions.py` while preserving AST control-plane span."""
    return _jira_stage_transitions._enforce_auto_gate_before_stage6(*args, **kwargs)

def _evaluate_auto_gate_status(*args, **kwargs):
    """Delegates `_evaluate_auto_gate_status` to `tools/_jira/stage_transitions.py` while preserving AST control-plane span."""
    return _jira_stage_transitions._evaluate_auto_gate_status(*args, **kwargs)

def _evaluate_qa_gate_progression(*args, **kwargs):
    """Delegates `_evaluate_qa_gate_progression` to `tools/_jira/qa_audit.py` while preserving AST control-plane span."""
    return _jira_qa_audit._evaluate_qa_gate_progression(*args, **kwargs)

def _has_non_fix_bug_resolution(*args, **kwargs):
    """Delegates `_has_non_fix_bug_resolution` to `tools/_jira/stage_transitions.py` while preserving AST control-plane span."""
    return _jira_stage_transitions._has_non_fix_bug_resolution(*args, **kwargs)

def _has_verified_ticket_evidence_bundle(*args, **kwargs):
    """Delegates `_has_verified_ticket_evidence_bundle` to `tools/_jira/qa_audit.py` while preserving AST control-plane span."""
    return _jira_qa_audit._has_verified_ticket_evidence_bundle(*args, **kwargs)

def _normalize_probe_id(*args, **kwargs):
    """Delegates `_normalize_probe_id` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates._normalize_probe_id(*args, **kwargs)

def _resolve_auto_escalated_origin_tier(*args, **kwargs):
    """Delegates `_resolve_auto_escalated_origin_tier` to `tools/_jira/qa_audit.py` while preserving AST control-plane span."""
    return _jira_qa_audit._resolve_auto_escalated_origin_tier(*args, **kwargs)

def _resolve_auto_gate_repo_root(*args, **kwargs):
    """Delegates `_resolve_auto_gate_repo_root` to `tools/_jira/stage_transitions.py` while preserving AST control-plane span."""
    return _jira_stage_transitions._resolve_auto_gate_repo_root(*args, **kwargs)

def _resolve_bounce_stage_ids(*args, **kwargs):
    """Delegates `_resolve_bounce_stage_ids` to `tools/_jira/stage_transitions.py` while preserving AST control-plane span."""
    return _jira_stage_transitions._resolve_bounce_stage_ids(*args, **kwargs)

def _sanitize_provenance_token(*args, **kwargs):
    """Delegates `_sanitize_provenance_token` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates._sanitize_provenance_token(*args, **kwargs)

def _validate_stage6_probe_window_and_reuse(*args, **kwargs):
    """Delegates `_validate_stage6_probe_window_and_reuse` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates._validate_stage6_probe_window_and_reuse(*args, **kwargs)

def _verify_bug_stage5_fix_evidence(*args, **kwargs):
    """Delegates `_verify_bug_stage5_fix_evidence` to `tools/_jira/issues_and_releases.py` while preserving AST control-plane span."""
    return _jira_issues_and_releases._verify_bug_stage5_fix_evidence(*args, **kwargs)

def _verify_stage_subtask_has_agent2_pass(*args, **kwargs):
    """Delegates `_verify_stage_subtask_has_agent2_pass` to `tools/_jira/stage_transitions.py` while preserving AST control-plane span."""
    return _jira_stage_transitions._verify_stage_subtask_has_agent2_pass(*args, **kwargs)

def append_post_hoc_rereview_queue_row(*args, **kwargs):
    """Delegates `append_post_hoc_rereview_queue_row` to `tools/_jira/weekly_reviews.py` while preserving AST control-plane span."""
    return _jira_weekly_reviews.append_post_hoc_rereview_queue_row(*args, **kwargs)

def count_final_review_bounces(*args, **kwargs):
    """Delegates `count_final_review_bounces` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates.count_final_review_bounces(*args, **kwargs)

def extract_stage6_probe_ids(*args, **kwargs):
    """Delegates `extract_stage6_probe_ids` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates.extract_stage6_probe_ids(*args, **kwargs)

def final_review_verdict(*args, **kwargs):
    """Delegates `final_review_verdict` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates.final_review_verdict(*args, **kwargs)

def gate_verdict(*args, **kwargs):
    """Delegates `gate_verdict` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates.gate_verdict(*args, **kwargs)

def get_stage6_provenance(*args, **kwargs):
    """Delegates `get_stage6_provenance` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates.get_stage6_provenance(*args, **kwargs)

def infer_vendor_for_model(*args, **kwargs):
    """Delegates `infer_vendor_for_model` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates.infer_vendor_for_model(*args, **kwargs)

def insert_post_hoc_rereview_queue_row_lines(*args, **kwargs):
    """Delegates `insert_post_hoc_rereview_queue_row_lines` to `tools/_jira/weekly_reviews.py` while preserving AST control-plane span."""
    return _jira_weekly_reviews.insert_post_hoc_rereview_queue_row_lines(*args, **kwargs)

def normalize_stage6_quota_probe(*args, **kwargs):
    """Delegates `normalize_stage6_quota_probe` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates.normalize_stage6_quota_probe(*args, **kwargs)

def parse_actor_provenance_from_comments(*args, **kwargs):
    """Delegates `parse_actor_provenance_from_comments` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates.parse_actor_provenance_from_comments(*args, **kwargs)

def parse_final_review_verdict_cli_args(*args, **kwargs):
    """Delegates `parse_final_review_verdict_cli_args` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates.parse_final_review_verdict_cli_args(*args, **kwargs)

def parse_stage6_provenance_fields(*args, **kwargs):
    """Delegates `parse_stage6_provenance_fields` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates.parse_stage6_provenance_fields(*args, **kwargs)

def parse_stage6_provenance_from_comments(*args, **kwargs):
    """Delegates `parse_stage6_provenance_from_comments` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates.parse_stage6_provenance_from_comments(*args, **kwargs)

def resolve_actor_agentapi_metadata(*args, **kwargs):
    """Delegates `resolve_actor_agentapi_metadata` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates.resolve_actor_agentapi_metadata(*args, **kwargs)

def resolve_agentapi_conversation_provenance(*args, **kwargs):
    """Delegates `resolve_agentapi_conversation_provenance` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates.resolve_agentapi_conversation_provenance(*args, **kwargs)

def validate_clean_review_text(*args, **kwargs):
    """Delegates `validate_clean_review_text` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates.validate_clean_review_text(*args, **kwargs)

def validate_gate_verdict_content(*args, **kwargs):
    """Delegates `validate_gate_verdict_content` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates.validate_gate_verdict_content(*args, **kwargs)

def validate_stage6_review_structure(*args, **kwargs):
    """Delegates `validate_stage6_review_structure` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates.validate_stage6_review_structure(*args, **kwargs)

def verify_stage2_id_reservations(*args, **kwargs):
    """Delegates `verify_stage2_id_reservations` to `tools/_jira/reservations.py` while preserving AST control-plane span."""
    return _jira_reservations.verify_stage2_id_reservations(*args, **kwargs)

def verify_stage6_pass_verdict(*args, **kwargs):
    """Delegates `verify_stage6_pass_verdict` to `tools/_jira/stage_gates.py` while preserving AST control-plane span."""
    return _jira_stage_gates.verify_stage6_pass_verdict(*args, **kwargs)

_register_originals(globals())

if __name__ == "__main__":
    _jira_cli.main(sys.argv, facade=globals())
