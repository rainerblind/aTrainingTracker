"""Modularized Jira subsystem `stage_gates` behind `tools/jira_util.py`."""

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

_SHELL_SUBSTITUTION_CORRUPTION_PATTERNS = (
    (re.compile(r"\(\s*,\s*\)"), "stripped comma-separated tokens '(, )'"),
    (re.compile(r"\(\s*[–—-]\s*,\s*\)|\(\s*,\s*[–—-]\s*\)"), "stripped range/list tokens '(–, )'"),
    (re.compile(r"\(\s*\.\.\s*\)"), "stripped range tokens '(..)'"),
    (re.compile(r"\bPASS\s*[—-]\s{2,}\("), "stripped identifier between 'PASS —' and '('"),
    (re.compile(r"\bnew\s+warnings\s+@\s*(?:\)|$)", re.IGNORECASE), "stripped path after '@'"),
    (re.compile(r"\b(?:Scope|Requirement\s+Phrasing\s*&\s*Scope)\s*\(\s*\)", re.IGNORECASE), "stripped identifier inside 'Scope ()'"),
)
_CLI_FLAG_TOKEN_RE = re.compile(r"^--?[a-zA-Z][a-zA-Z0-9_-]*(?:=.*)?$")


def resolve_text_input(text_or_file):
    """
    ATT-9519 / Finding C-05:
    Resolves review/stage/comment body from stdin ('-'), '@file', or inline string.
    Raises ValueError if an explicit '@file' path does not exist.
    """
    if text_or_file is None:
        return ""
    raw = str(text_or_file)
    if raw == "-":
        return sys.stdin.read()
    if raw.startswith("@"):
        fpath = raw[1:]
        if not fpath or not os.path.exists(fpath):
            raise ValueError(
                f"Input file '{fpath}' specified via '{raw}' does not exist. "
                "Provide a valid @file path or '-' with single-quoted stdin heredoc (<<'EOF')."
            )
        with open(fpath, "r", encoding="utf-8") as f:
            return f.read()
    return raw


def validate_clean_review_text(text, context="review"):
    """
    ATT-9519 / Finding C-05:
    Rejects empty bodies, CLI-flag-only bodies (e.g. '--bounce-target=implementation'),
    and text corrupted by bash backtick command substitution.
    Returns (is_valid: bool, errors: list[str]).
    """
    content = str(text or "").strip()
    if not content:
        return False, [f"{context} body is empty. Pass complete text via @file or stdin ('- <<\\'EOF\\'')."]

    tokens = content.split()
    if tokens:
        idx = 0
        all_flags = True
        while idx < len(tokens):
            tok = tokens[idx]
            if _CLI_FLAG_TOKEN_RE.match(tok):
                if "=" not in tok and idx + 1 < len(tokens) and not tokens[idx + 1].startswith("-"):
                    idx += 2
                else:
                    idx += 1
            else:
                all_flags = False
                break
        if all_flags:
            return False, [
                f"{context} body consists solely of CLI flags ({content!r}). "
                "Place flags separately and pass complete review text via @file or stdin ('- <<\\'EOF\\'')."
            ]

    errors = []
    for pat, desc in _SHELL_SUBSTITUTION_CORRUPTION_PATTERNS:
        if pat.search(content):
            errors.append(
                f"Detected likely shell backtick command substitution corruption ({desc}). "
                "NEVER pass backticked text in double-quoted bash strings; use @file or stdin ('- <<\\'EOF\\'')."
            )
    return (len(errors) == 0), errors


KNOWN_STAGE6_PROVENANCE_KEYS = (
    "vendor",
    "model",
    "author_vendor",
    "independent",
    "fallback",
    "author_model",
    "quota_probe",
    "probe_conv_id",
    "sonnet_probe_conv_id",
    "opus_probe_conv_id",
    "probe_ts",
    "circuit_breaker",
    "conv_id",
    "plan_model",
    "requested_model",
)
STAGE6_PROVENANCE_KEY_BOUNDARY_RE = re.compile(
    r"(?:^|\s)(" + "|".join(KNOWN_STAGE6_PROVENANCE_KEYS) + r")="
)
STAGE6_PROVENANCE_LINE_RE = re.compile(r"\[STAGE6-PROVENANCE\s+([^\]]+)\]")


def parse_stage6_provenance_fields(tag_body):
    """
    Parse key=value pairs inside a single [STAGE6-PROVENANCE ...] body without truncating
    at literal spaces or embedded '=' inside quota_probe=... / fallback=... (ATT-10502 / Q50-02).
    """
    text = str(tag_body or "").strip()
    if not text:
        return {}
    matches = list(STAGE6_PROVENANCE_KEY_BOUNDARY_RE.finditer(text))
    if not matches:
        fields = {}
        for token in text.split():
            if "=" in token:
                k, v = token.split("=", 1)
                k_clean = k.strip()
                v_clean = v.strip()
                if k_clean and v_clean:
                    fields[k_clean] = v_clean
        return fields

    fields = {}
    prefix = text[: matches[0].start()].strip()
    if prefix:
        for token in prefix.split():
            if "=" in token:
                k, v = token.split("=", 1)
                k_clean = k.strip()
                v_clean = v.strip()
                if k_clean and v_clean:
                    fields[k_clean] = v_clean

    for idx, match in enumerate(matches):
        key = match.group(1)
        val_start = match.end()
        val_end = matches[idx + 1].start() if idx + 1 < len(matches) else len(text)
        raw_val = text[val_start:val_end].strip()
        if not raw_val:
            continue
        if key in ("quota_probe", "fallback"):
            fields[key] = raw_val
        else:
            parts = raw_val.split()
            if parts:
                fields[key] = parts[0]
                for extra in parts[1:]:
                    if "=" in extra:
                        ek, ev = extra.split("=", 1)
                        ek_clean = ek.strip()
                        ev_clean = ev.strip()
                        if ek_clean and ev_clean:
                            fields[ek_clean] = ev_clean
    return fields


def parse_stage6_provenance_from_comments(comments):
    """
    Extract [STAGE6-PROVENANCE key=value ...] tag dicts from Jira comments in chronological order.
    """
    records = []
    for c in (comments or []):
        body = ju.extract_text_from_comment_body((c or {}).get("body", ""))
        if not body:
            continue
        created_ts = (c or {}).get("created")
        for match in STAGE6_PROVENANCE_LINE_RE.finditer(body):
            fields = parse_stage6_provenance_fields(match.group(1))
            if fields:
                if created_ts:
                    fields["comment_created"] = created_ts
                records.append(fields)
    return records


def get_stage6_provenance(ticket_key, role="agent2", config=None):
    """
    Fetch the latest Stage 6 [STAGE6-PROVENANCE ...] metadata for ticket_key from Jira
    (preferring the latest [FINAL REVIEW (AGENT) — PASS] comment if tagged, else latest provenance tag).
    Returns a dict (empty dict if unavailable or untagged).
    """
    if config is None:
        config = ju.get_config(role=role)
    base = config["JIRA_URL"].rstrip("/")
    issue_info = ju.jira_request(
        f"{base}/rest/api/2/issue/{ticket_key}?fields=comment",
        role=role,
    )
    comments = (issue_info.get("fields") or {}).get("comment", {}).get("comments", []) or []
    for c in reversed(comments):
        body = ju.extract_text_from_comment_body((c or {}).get("body", ""))
        if ju.FINAL_REVIEW_PASS_RE.search(body):
            provs = parse_stage6_provenance_from_comments([c])
            if provs:
                return provs[-1]
    all_provs = parse_stage6_provenance_from_comments(comments)
    return all_provs[-1] if all_provs else {}


def verify_stage6_pass_verdict(ticket_key, role="agent2", config=None, repo_root=None):
    """
    ATT-9519 / Finding C-05 / ATT-10568:
    Verifies that a Jira parent ticket has an explicit [FINAL REVIEW (AGENT) — PASS]
    verdict comment AND (for tier-b/tier-c or any ticket with an auto-gate record)
    no unresolved auto-gate FAIL / missing auto-gate PASS before squash-merge onto sprint/<SPRINT_NAME>.
    Returns (has_pass: bool, message: str).
    """
    if config is None:
        config = ju.get_config(role=role)
    base = config["JIRA_URL"].rstrip("/")
    issue_info = ju.jira_request(
        f"{base}/rest/api/2/issue/{ticket_key}?fields=comment,status,labels,{ju.RISK_TIER_FIELD_ID}",
        role=role,
    )
    fields_data = issue_info.get("fields") or {}
    comments = fields_data.get("comment", {}).get("comments", []) or []
    has_stage6_pass = any(
        ju.FINAL_REVIEW_PASS_RE.search(ju.extract_text_from_comment_body(c.get("body", "")))
        for c in reversed(comments)
    )
    if not has_stage6_pass:
        return (
            False,
            f"No [FINAL REVIEW (AGENT) — PASS] verdict comment found on {ticket_key} (ATT-9519 / Finding C-05). "
            "Execute 'jira_util.py --as agent2 final-review-verdict <KEY> PASS @file' (or stdin '-') before --merge-ticket.",
        )

    gate_ok, gate_msg = ju._enforce_auto_gate_before_stage6(
        ticket_key,
        fields_data,
        comments,
        action_label="merge-ticket",
        config=config,
        repo_root=repo_root,
        exit_on_fail=False,
    )
    if not gate_ok:
        return False, gate_msg
    return True, f"Verified Stage 6 PASS verdict record on {ticket_key}."


def validate_gate_verdict_content(text):
    """
    Validates that a Gate 1-5 review verdict contains structured checklist items
    and at least one concrete verified evidence reference (REQ-PRO-107.2).
    Returns (is_valid: bool, errors: list[str]).
    """
    if not text or not str(text).strip():
        return False, ["Gate verdict comment is empty."]

    content = str(text)

    # 1. Structured checklist patterns
    checklist_pats = [
        r'\[[xX✓]\]',
        r'\bPASS:\b',
        r'\bPASSED\b',
        r'^[*-]\s+\*\*[^*]+\*\*:\s*(?:PASS|Verified|OK|Checked|I\.O\.|Freigabe)',
        r'[✓✔]',
    ]
    has_checklist = any(re.search(pat, content, re.MULTILINE | re.IGNORECASE) for pat in checklist_pats)

    # 2. Concrete evidence references
    evidence_pats = [
        r'[a-zA-Z0-9_\-./]+\.[a-zA-Z0-9]+:\d+',  # file:line (e.g. tools/jira_util.py:1450)
        r'\b[0-9a-f]{7,40}\b',                   # commit SHA
        r'\b(?:BUILD SUCCESSFUL|testDebugUnitTest|Ran \d+ tests?|tests?, 0 failures|exit code 0)\b', # test outputs
        r'\b(?:REQ-[A-Z]+-\d+|TST-[A-Z]+-\d+)\b', # REQ/TST tokens
    ]
    has_evidence = any(re.search(pat, content, re.IGNORECASE) for pat in evidence_pats)

    errors = []
    if not has_checklist:
        errors.append("Missing structured checklist items (e.g. '[x]', 'PASS:', '✓', or '* **Check**: PASS').")
    if not has_evidence:
        errors.append("Missing concrete verified evidence reference (e.g. 'file:line', commit SHA [0-9a-f]{7,40}, test execution hash, or test output).")

    return (len(errors) == 0), errors


def gate_verdict(subtask_key, verdict_arg, text_or_file, role="agent2", file_escape_bug=False, escape_severity="major"):
    """
    Composite Gate-Verdict Command for agent2 (ATT-4290 Process Improvement #2).
    Hardwired to role='agent2' (Anti-Spoofing lock).
    1. For [Analysis] subtasks on PASS: validates Change-Request Impact Analysis deliverable (REQ-PRO-064.3).
    2. For [Req & Test Spec] subtasks on PASS: validates REQ/TST ID reservation provenance (REQ-PRO-106.3).
    3. Validates structured checklist and concrete evidence reference on all Gate 1-5 passes (REQ-PRO-107.2).
    4. Assigns subtask_key to agent2.
    5. Posts text_or_file as a role-attributed agent2 audit comment on subtask_key.
    6. If PASS: transitions subtask_key via 'freigabe' (closes sub-task to Erledigt, advances parent, and injects next stage SKILL.md).
    7. If REVISION: transitions subtask_key back to 'in_progress' and assigns to agent1.
    """
    ju._require_agent2_role(role, "issuing Gate 1-5 verdicts via gate-verdict")
    auditor_role = "agent2"
    verdict_norm = (verdict_arg or "").strip().upper()
    if verdict_norm in ("PASS", "RECOMMEND PASS", "FREIGABE", "APPROVED"):
        is_pass = True
    elif verdict_norm in ("REVISION", "RECOMMEND REVISION", "CHALLENGED", "REWORK", "FAIL"):
        is_pass = False
    else:
        print(f"Error: Invalid verdict '{verdict_arg}'. Expected PASS or REVISION.", file=sys.stderr)
        sys.exit(1)

    # REQ-PRO-107.2: Suspiciously rapid reviews (< 5 seconds elapsed between subtask start and verdict)
    try:
        start_time = ju.get_subtask_start_time(subtask_key, role=auditor_role)
        if start_time:
            now = ju.datetime.now(timezone.utc)
            elapsed_sec = (now - start_time).total_seconds()
            if elapsed_sec < 5.0:
                print(
                    f"[AUDIT WARNING] Rapid Gate Review (< 5s): Subtask {subtask_key} reviewed after {elapsed_sec:.1f}s. ASPICE SUP.1 requires rigorous verification.",
                    file=sys.stderr,
                )
    except (Exception, SystemExit) as _exc:
        _log_swallowed_exception("stage_gates.gate_verdict:311", _exc)

    try:
        comment_content = resolve_text_input(text_or_file)
    except ValueError as err:
        print(f"Error: {err}", file=sys.stderr)
        sys.exit(1)

    is_clean_text, clean_errors = validate_clean_review_text(comment_content, context="Gate verdict")
    if not is_clean_text:
        print(f"Error: Gate verdict rejected for {subtask_key} (ATT-9519):", file=sys.stderr)
        for err in clean_errors:
            print(f"  - {err}", file=sys.stderr)
        sys.exit(1)

    if is_pass:
        # REQ-PRO-107.2: Evidence-Backed Gate 1-5 Checklist Validation
        is_valid_evidence, evidence_errors = validate_gate_verdict_content(comment_content)
        if not is_valid_evidence:
            print(
                f"Error: Gate approval rejected for {subtask_key}. Gate verdict must contain a structured checklist and at least one concrete verified evidence reference (REQ-PRO-107.2):",
                file=sys.stderr,
            )
            for err in evidence_errors:
                print(f"  - {err}", file=sys.stderr)
            sys.exit(1)
        # ATT-6157 / REQ-PRO-064.3: Validate Impact Analysis on [Analysis] subtasks before approval
        summary, desc, parent_key = ju.get_subtask_summary_and_desc(subtask_key, role=auditor_role)
        if summary and re.search(r"\[analysis(?:\s*-\s*bounce\s*\d+)?\]", summary, re.IGNORECASE):
            eval_text = desc or ""
            if parent_key:
                cand = os.path.join("docs", "engineering", "analysis", f"{parent_key}_analysis.md")
                if os.path.exists(cand):
                    try:
                        with open(cand, "r", encoding="utf-8") as f:
                            local_text = f.read()
                        if local_text and re.search(r"Impact\s+Analysis", local_text, re.IGNORECASE):
                            eval_text = local_text
                    except Exception as _exc:
                        _log_swallowed_exception("stage_gates.gate_verdict:350", _exc)
            if ju.validate_impact_analysis_section:
                is_valid, errors = ju.validate_impact_analysis_section(eval_text)
                if not is_valid:
                    print(
                        f"Error: Gate 1 approval rejected for {subtask_key}. Stage 1 deliverable missing or invalid Change Impact Analysis section:",
                        file=sys.stderr,
                    )
                    for err in errors:
                        print(f"  - {err}", file=sys.stderr)
                    sys.exit(1)

        # ATT-8149 / REQ-PRO-106.3: Validate REQ/TST ID reservation on [Req & Test Spec] subtasks before approval
        if summary and re.search(r"^\[(req\s*&\s*test\s*spec|req/test\s*spec|test-spec|test\s*spec|specification|spec)(?:\s*-\s*bounce\s*\d+)?\]", summary, re.IGNORECASE):
            eval_text = desc or ""
            if parent_key:
                cand = os.path.join("docs", "engineering", "test_specs", f"{parent_key}_test_spec.md")
                if os.path.exists(cand):
                    try:
                        with open(cand, "r", encoding="utf-8") as f:
                            local_text = f.read()
                        if local_text:
                            eval_text = local_text
                    except Exception as _exc:
                        _log_swallowed_exception("stage_gates.gate_verdict:374", _exc)
            is_valid, errors = ju.verify_stage2_id_reservations(subtask_key, eval_text, parent_key=parent_key)
            if not is_valid:
                print(
                    f"Error: Gate 2 approval rejected for {subtask_key}. Stage 2 deliverable failed ID reservation provenance check:",
                    file=sys.stderr,
                )
                for err in errors:
                    print(f"  - {err}", file=sys.stderr)
                sys.exit(1)

        # ATT-8165 / REQ-PRO-121.2: Enforce fix-verification evidence on Stage 5 [Test] subtasks for Bug parents
        if summary and re.search(r"^\[(test|verification)(?:\s*-\s*bounce\s*\d+)?\]", summary, re.IGNORECASE) and parent_key:
            ju._verify_bug_stage5_fix_evidence(parent_key, comment_content, desc or "", role=auditor_role)

        ju.assign_issue(subtask_key, auditor_role, role=auditor_role)
        ju.add_comment(subtask_key, comment_content, role=auditor_role)
        ju.transition_issue(subtask_key, "freigabe", role=auditor_role, inject_context=True)
        print(f"GATE_VERDICT: PASS recorded on {subtask_key} by {auditor_role}.")
    else:
        ju.assign_issue(subtask_key, auditor_role, role=auditor_role)
        ju.add_comment(subtask_key, comment_content, role=auditor_role)
        ju.transition_issue(subtask_key, "in_progress", role=auditor_role, inject_context=False)
        ju.assign_issue(subtask_key, "agent1", role=auditor_role)
        print(f"GATE_VERDICT: REVISION recorded on {subtask_key} by {auditor_role} (reassigned to agent1).")
        if file_escape_bug:
            summary, _, parent_key = ju.get_subtask_summary_and_desc(subtask_key, role=auditor_role)
            reason_txt = comment_content
            esc_summary = f"Process-Escape: Gate REVISION on {parent_key or subtask_key} ({subtask_key})"
            esc_desc = (
                f"h2. Process Escape Problem Record (SUP.9)\n"
                f"* *Source*: Gate REVISION on {subtask_key} ({summary or 'Gate Subtask'})\n"
                f"* *Parent Ticket*: {parent_key or 'N/A'}\n\n"
                f"h3. Audit Finding\n{reason_txt}\n"
            )
            ju.create_process_escape_bug(
                summary=esc_summary,
                description=esc_desc,
                severity=escape_severity,
                source="gate-revision",
                ticket_key=parent_key or subtask_key,
                role=auditor_role,
            )



def _normalize_probe_id(raw_id):
    """Normalize a probe conversation ID (collapsing full UUIDs and prefixed 8+ hex tokens to 8-hex prefix)."""
    cleaned = _sanitize_provenance_token(raw_id, max_len=128)
    if not cleaned:
        return None
    low = cleaned.lower()
    m_uuid = ju.STAGE6_PROBE_UUID_RE.fullmatch(low)
    if m_uuid:
        return m_uuid.group(1)
    if re.fullmatch(r"[0-9a-f]{8,}", low):
        return low[:8]
    m_tok = ju.STAGE6_PROBE_CONV_TOKEN_RE.fullmatch(low)
    if m_tok:
        return m_tok.group(1)[:8]
    return low


def extract_stage6_probe_ids(prov_or_text):
    """
    Extract normalized probe conversation IDs from a [STAGE6-PROVENANCE ...] tag dict or text
    (checking explicit probe_conv_id plus embedded UUID, truncated UUID, *_probe_<hex>,
    conv_<hex>, and KW50 probe-context tokens in quota_probe/fallback while ignoring
    unrelated 8-hex git SHAs). Used to enforce fresh per-verdict probes (ATT-10105 / ATT-10502).
    """
    ids = set()
    if not prov_or_text:
        return ids
    if isinstance(prov_or_text, dict):
        for k in ("probe_conv_id", "sonnet_probe_conv_id", "opus_probe_conv_id"):
            norm = _normalize_probe_id(prov_or_text.get(k)) if prov_or_text.get(k) else None
            if norm:
                ids.add(norm)
        texts = [prov_or_text.get("quota_probe") or "", prov_or_text.get("fallback") or ""]
    else:
        texts = [str(prov_or_text)]
    for text in texts:
        if not text:
            continue
        for m in ju.STAGE6_PROBE_UUID_RE.finditer(text):
            ids.add(m.group(1).lower())
        for m in ju.STAGE6_PROBE_TRUNCATED_UUID_RE.finditer(text):
            ids.add(m.group(1).lower())
        for m in ju.STAGE6_PROBE_CONV_TOKEN_RE.finditer(text):
            ids.add(m.group(1).lower()[:8])
        for m in ju.STAGE6_PROBE_CONTEXT_TOKEN_RE.finditer(text):
            tok = m.group(1) or m.group(2)
            if tok:
                ids.add(tok.lower())
    return ids


def _sanitize_provenance_token(value, max_len=512):
    """Sanitize a single provenance tag value so [STAGE6-PROVENANCE ...] remains single-line and space-delimited."""
    if value is None:
        return None
    cleaned = re.sub(r"[\s\[\]]+", "_", str(value).strip()).strip("_")
    if not cleaned:
        return None
    if len(cleaned) > max_len:
        orig_len = len(cleaned)
        cut = max_len
        for m in ju.STAGE6_PROBE_UUID_RE.finditer(cleaned):
            if m.start() < cut < m.end():
                cut = m.start()
                break
        if cut < orig_len and cleaned[cut] not in ";,_":
            lo = max(0, cut - 128)
            for sep in (";", ",", "_"):
                idx = cleaned.rfind(sep, lo, cut)
                if idx > 0:
                    cut = idx
                    break
        cleaned = cleaned[:cut].rstrip("_;,") or cleaned[:max_len]
        print(f"Warning: _sanitize_provenance_token truncated token ({orig_len} -> {len(cleaned)} chars, cap={max_len}).", file=sys.stderr)
    return cleaned


def normalize_stage6_quota_probe(quota_probe):
    """
    Normalize Stage 6 quota_probe input (inline text, JSON string, or @file path)
    into a compact token suitable for [STAGE6-PROVENANCE ... quota_probe=...].
    """
    if quota_probe is None:
        return None
    raw_input = str(quota_probe).strip()
    if not raw_input:
        return None
    if raw_input.startswith("@"):
        raw_text = resolve_text_input(raw_input).strip()
    else:
        raw_text = raw_input
    if not raw_text:
        return None
    if raw_text.startswith(("{", "[")):
        try:
            parsed = json.loads(raw_text)
            if isinstance(parsed, dict):
                model_name = parsed.get("model") or parsed.get("model_id")
                rem = parsed.get("remaining_percent")
                if rem is None:
                    rem = parsed.get("quota_remaining")
                if rem is None:
                    rem = parsed.get("quota")
                if model_name is not None and rem is not None:
                    rem_str = f"{rem}%" if not str(rem).endswith("%") else str(rem)
                    return _sanitize_provenance_token(f"{model_name}:{rem_str}")
                raw_text = json.dumps(parsed, separators=(",", ":"), sort_keys=True)
            elif isinstance(parsed, list):
                raw_text = json.dumps(parsed, separators=(",", ":"), sort_keys=True)
        except (ValueError, TypeError) as _exc:
            _log_swallowed_exception("stage_gates.normalize_stage6_quota_probe:529", _exc)
    return _sanitize_provenance_token(raw_text)


def infer_vendor_for_model(model_name):
    """
    Deterministically infer canonical AI vendor ('anthropic', 'google', 'openai', 'human')
    from a model ID, placeholder ID, or '<vendor>/<model>' string (ATT-10510 / Q50-12).
    Returns None when unknown/unspecified.
    """
    raw = str(model_name or "").strip()
    if not raw:
        return None
    if raw in ju.KNOWN_PLAN_MODEL_METADATA:
        return ju.KNOWN_PLAN_MODEL_METADATA[raw]["vendor"]
    low = raw.lower()
    if low in ("unspecified", "none", "null", "unknown", "n/a", "tbd", "pending"):
        return None
    if "/" in low:
        prefix = low.split("/", 1)[0].strip()
        if prefix in ("anthropic", "google", "openai", "human"):
            return prefix
    if low.startswith(("claude-", "sonnet-", "opus-", "haiku-")):
        return "anthropic"
    if low.startswith("gemini-") or low in ("flash", "pro", "flash-lite", "flash_lite", "hydrogen", "helium"):
        return "google"
    if low.startswith("gpt-"):
        return "openai"
    if low == "human-only":
        return "human"
    return None


def _resolve_transcript_model(conv_id, brain_dir=None):
    """
    Best-effort fallback to inspect the local Antigravity conversation transcript.jsonl
    for the executed PLANNER_RESPONSE model when agentapi metadata only exposes a generic placeholder.
    """
    clean_cid = _sanitize_provenance_token(conv_id, max_len=128)
    if not clean_cid or "/" in clean_cid or "\\" in clean_cid or ".." in clean_cid:
        return None
    base_dir = brain_dir or os.environ.get("ANTIGRAVITY_BRAIN_DIR") or os.path.expanduser("~/.gemini/antigravity/brain")
    t_path = os.path.join(base_dir, clean_cid, ".system_generated", "logs", "transcript.jsonl")
    if not os.path.isfile(t_path):
        return None
    latest_model = None
    try:
        with open(t_path, "r", encoding="utf-8", errors="replace") as fh:
            for idx, line in enumerate(fh):
                if idx > 200:
                    break
                if '"model"' not in line:
                    continue
                try:
                    entry = json.loads(line)
                except Exception:
                    continue
                if isinstance(entry, dict) and entry.get("type") == "PLANNER_RESPONSE":
                    cand = entry.get("model")
                    if cand and isinstance(cand, str):
                        tok = _sanitize_provenance_token(cand, max_len=128)
                        if tok and not tok.startswith("MODEL_PLACEHOLDER_") and tok.lower() != "unspecified":
                            latest_model = tok
    except Exception:
        return None
    return latest_model


def resolve_actor_agentapi_metadata(
    conv_id=None,
    timeout=5,
    include_transcript=True,
    env=None,
    metadata_resolver=None,
    brain_dir=None,
):
    """
    Resolve the active actor's model, vendor, plan_model, requested_model, and conv_id
    from `agentapi get-conversation-metadata` (and ANTIGRAVITY_CONVERSATION_ID /
    ANTIGRAVITY_SOURCE_METADATA / transcript fallback) without failing offline tests (ATT-10510 / Q50-12).
    """
    env_map = os.environ if env is None else env
    raw_cid = (conv_id or "").strip() if conv_id is not None else ""
    if not raw_cid:
        raw_cid = (env_map.get("ANTIGRAVITY_CONVERSATION_ID") or "").strip()
    if not raw_cid:
        src_meta = (env_map.get("ANTIGRAVITY_SOURCE_METADATA") or "").strip()
        if src_meta:
            try:
                parsed_meta = json.loads(src_meta)
                if isinstance(parsed_meta, dict):
                    raw_cid = str(
                        parsed_meta.get("conversationId")
                        or (parsed_meta.get("tool") or {}).get("conversationId")
                        or ""
                    ).strip()
            except Exception:
                raw_cid = ""

    clean_cid = _sanitize_provenance_token(raw_cid, max_len=128) if raw_cid else None
    result = {
        "conv_id": clean_cid,
        "plan_model": None,
        "requested_model": None,
        "model": None,
        "vendor": None,
    }
    if not clean_cid:
        return result

    resolver_fn = metadata_resolver or (lambda cid: ju.resolve_agentapi_conversation_provenance(cid, timeout=timeout))
    meta = {}
    try:
        meta = resolver_fn(clean_cid) or {}
    except Exception:
        meta = {}

    plan_model = _sanitize_provenance_token(meta.get("plan_model"), max_len=128) if meta.get("plan_model") else None
    req_model = _sanitize_provenance_token(meta.get("requested_model"), max_len=128) if meta.get("requested_model") else None
    result["plan_model"] = plan_model
    result["requested_model"] = req_model

    resolved_model = None
    if req_model and req_model.lower() not in ("none", "null", "unspecified") and not req_model.startswith("MODEL_PLACEHOLDER_"):
        resolved_model = req_model
    elif plan_model and plan_model in ju.KNOWN_PLAN_MODEL_METADATA:
        resolved_model = ju.KNOWN_PLAN_MODEL_METADATA[plan_model]["model"]
    elif include_transcript:
        resolved_model = _resolve_transcript_model(clean_cid, brain_dir=brain_dir)

    if not resolved_model and plan_model and plan_model.lower() not in ("none", "null", "unspecified"):
        resolved_model = plan_model

    resolved_vendor = None
    if plan_model and plan_model in ju.KNOWN_PLAN_MODEL_METADATA:
        resolved_vendor = ju.KNOWN_PLAN_MODEL_METADATA[plan_model]["vendor"]
    if not resolved_vendor and resolved_model:
        resolved_vendor = infer_vendor_for_model(resolved_model)

    result["model"] = resolved_model
    result["vendor"] = resolved_vendor
    return result


ACTOR_PROVENANCE_LINE_RE = re.compile(r"\[ACTOR-PROVENANCE\s+([^\]]+)\]")


def parse_actor_provenance_from_comments(comments):
    """Extract [ACTOR-PROVENANCE key=value ...] tag dicts from Jira comments in chronological order."""
    records = []
    for c in (comments or []):
        body = ju.extract_text_from_comment_body((c or {}).get("body", ""))
        if not body:
            continue
        for match in ACTOR_PROVENANCE_LINE_RE.finditer(body):
            fields = parse_stage6_provenance_fields(match.group(1))
            if fields:
                records.append(fields)
    return records


def get_actor_provenance(ticket_key, actor_role="agent1", role="agent2", config=None):
    """Fetch the latest [ACTOR-PROVENANCE ...] metadata for ticket_key matching actor_role."""
    if config is None:
        config = ju.get_config(role=role)
    base = config["JIRA_URL"].rstrip("/")
    issue_info = ju.jira_request(
        f"{base}/rest/api/2/issue/{ticket_key}?fields=comment",
        role=role,
    )
    comments = (issue_info.get("fields") or {}).get("comment", {}).get("comments", []) or []
    records = parse_actor_provenance_from_comments(comments)
    want_role = (actor_role or "").strip().lower()
    for rec in reversed(records):
        rec_role = (rec.get("role") or "").strip().lower()
        if not want_role or not rec_role or rec_role == want_role:
            return rec
    return {}


def resolve_agentapi_conversation_provenance(conv_id, timeout=5, brain_dir=None):
    """
    Safely query `agentapi get-conversation-metadata <conv_id>` and local `transcript.jsonl`
    to extract verified `plan_model`, `requested_model`, `planner_steps`, and `created_at` offline-safely.
    """
    clean_conv_id = _sanitize_provenance_token(conv_id, max_len=128)
    result = {"conv_id": clean_conv_id, "plan_model": None, "requested_model": None, "planner_steps": None, "created_at": None}
    if not clean_conv_id:
        return result
    try:
        proc = subprocess.run(
            ["agentapi", "get-conversation-metadata", clean_conv_id],
            capture_output=True, text=True, timeout=timeout, check=False,
        )
        if proc.returncode == 0 and proc.stdout.strip():
            payload = json.loads(proc.stdout)
            conv_meta = payload.get("response", {}).get("conversationMetadata", {})
            meta = conv_meta.get("metadata", {}) if isinstance(conv_meta, dict) else {}
            if not isinstance(meta, dict):
                meta = {}
            raw_created = (
                meta.get("createdAt") or meta.get("createdTime") or meta.get("created_at")
                or (conv_meta.get("createdAt") or conv_meta.get("createdTime") if isinstance(conv_meta, dict) else None)
            )
            if raw_created:
                result["created_at"] = _sanitize_provenance_token(raw_created, max_len=64)
            planner_cfg = (
                meta.get("staticConfig", {}).get("cascadeConfig", {}).get("plannerConfig", {})
                or meta.get("agentScript", {}).get("config", {}).get("cascadeConfig", {}).get("plannerConfig", {})
            )
            if isinstance(planner_cfg, dict):
                if planner_cfg.get("planModel"):
                    result["plan_model"] = _sanitize_provenance_token(planner_cfg["planModel"], max_len=128)
                if planner_cfg.get("requestedModel"):
                    result["requested_model"] = _sanitize_provenance_token(planner_cfg["requestedModel"], max_len=128)
                for sk in ("plannerSteps", "planner_steps"):
                    if planner_cfg.get(sk) is not None:
                        result["planner_steps"] = int(planner_cfg[sk])
    except Exception as _exc:
        _log_swallowed_exception("stage_gates.resolve_agentapi_conversation_provenance:748", _exc)
    try:
        if (result["planner_steps"] is None or result["created_at"] is None) and "/" not in clean_conv_id and "\\" not in clean_conv_id and ".." not in clean_conv_id:
            bdir = brain_dir or os.environ.get("ANTIGRAVITY_BRAIN_DIR") or os.path.expanduser("~/.gemini/antigravity/brain")
            t_path = os.path.join(bdir, clean_conv_id, ".system_generated", "logs", "transcript.jsonl")
            if os.path.isfile(t_path):
                need_steps = result["planner_steps"] is None
                steps = 0
                checked_first = False
                with open(t_path, "r", encoding="utf-8", errors="replace") as fh:
                    for ln in fh:
                        if not checked_first and ln.strip():
                            checked_first = True
                            if result["created_at"] is None:
                                try:
                                    first_obj = json.loads(ln)
                                    if isinstance(first_obj, dict):
                                        c_raw = first_obj.get("created_at") or first_obj.get("createdAt") or first_obj.get("createdTime")
                                        if c_raw:
                                            result["created_at"] = _sanitize_provenance_token(c_raw, max_len=64)
                                except Exception as _exc:
                                    _log_swallowed_exception("stage_gates.resolve_agentapi_conversation_provenance:769", _exc)
                            if not need_steps:
                                break
                        if need_steps and '"PLANNER_RESPONSE"' in ln:
                            try:
                                if json.loads(ln).get("type") == "PLANNER_RESPONSE":
                                    steps += 1
                            except Exception as _exc:
                                _log_swallowed_exception("stage_gates.resolve_agentapi_conversation_provenance:777", _exc)
                if need_steps:
                    result["planner_steps"] = steps
    except Exception as _exc:
        _log_swallowed_exception("stage_gates.resolve_agentapi_conversation_provenance:781", _exc)
    return result


def count_final_review_bounces(comments):
    """Counts how many Stage 6 [FINAL REVIEW (AGENT) — BOUNCE X/3] comments exist on a parent issue."""
    max_bounce = 0
    count = 0
    for c in (comments or []):
        body = ju.extract_text_from_comment_body(c.get("body", ""))
        m = ju.FINAL_REVIEW_BOUNCE_RE.search(body)
        if m:
            count += 1
            num_str = m.group(1) or m.group(2)
            try:
                b_num = int(num_str)
                if b_num > max_bounce:
                    max_bounce = b_num
            except (ValueError, TypeError) as _exc:
                _log_swallowed_exception("stage_gates.count_final_review_bounces:800", _exc)
    return max(count, max_bounce)


def validate_stage6_review_structure(report_text):
    """
    REQ-PRO-109.4 / ATT-8154:
    Validates that a Stage 6 Final Review report contains structured Pros/Cons/Recommendation
    sections (Markdown headers '###' / 'h3.', bold bullets '* *Pros*:', '* **Pros**:') or a comparison table
    with >= 2 evaluated options, rejecting bare keyword stuffing.
    Returns (is_valid, list_of_errors).
    """
    if not report_text or not report_text.strip():
        return False, ["Review report is empty."]

    # Option 1: Comparison table with >= 2 options
    table_lines = [l.strip() for l in report_text.splitlines() if l.strip().startswith("|")]
    if len(table_lines) >= 3:
        header_lower = table_lines[0].lower()
        if ("pro" in header_lower or "vorteil" in header_lower) and ("con" in header_lower or "nachteil" in header_lower):
            data_rows = [l for l in table_lines[1:] if not re.match(r"^\|\s*:?---+", l)]
            if len(data_rows) >= 2:
                return True, []

    # Option 2: Structured ceremony sections / bullets
    errors = []
    pros_pattern = re.compile(
        r"(?:^|\n)\s*(?:\*+|\#+|h[1-6]\.)\s*\*?\*?(?:pros|vorteile|pro\b)",
        re.IGNORECASE,
    )
    cons_pattern = re.compile(
        r"(?:^|\n)\s*(?:\*+|\#+|h[1-6]\.)\s*\*?\*?(?:cons|nachteile|auffälligkeiten|defects\s+identified|contra\b)",
        re.IGNORECASE,
    )
    rec_pattern = re.compile(
        r"(?:^|\n)\s*(?:\*+|\#+|h[1-6]\.)\s*\*?\*?(?:würdest\s+du\s+das\s+freigeben|freigabe[- ]empfehlung|empfehlung|recommendation)",
        re.IGNORECASE,
    )

    pros_match = pros_pattern.search(report_text)
    cons_match = cons_pattern.search(report_text)
    rec_match = rec_pattern.search(report_text)

    if not pros_match:
        errors.append("Missing structured 'Pros' section header (e.g. '* *Pros*:')")
    if not cons_match:
        errors.append("Missing structured 'Cons / Auffälligkeiten' section header (e.g. '* *Cons*:')")
    if not rec_match:
        errors.append("Missing structured 'Würdest du das freigeben? (Freigabe-Empfehlung)' section header")

    if not errors:
        pos = sorted([(pros_match.start(), "pros"), (cons_match.start(), "cons"), (rec_match.start(), "rec")])
        for idx, (p_start, name) in enumerate(pos):
            next_start = pos[idx + 1][0] if idx + 1 < len(pos) else len(report_text)
            section_content = report_text[p_start:next_start].strip()
            lines = [l.strip() for l in section_content.splitlines() if l.strip()]
            if len(lines) <= 1:
                errors.append(f"Structured '{name}' section header has no substantive content/bullets below it")

    return len(errors) == 0, errors


def _resolve_utc_timestamp_arg(now_utc):
    """Resolve optional now_utc test override (ISO string or datetime) to timezone-aware UTC datetime."""
    if isinstance(now_utc, str):
        parsed = ju._parse_jira_timestamp_utc(now_utc)
        if parsed is None:
            print(f"Error: Invalid now_utc timestamp '{now_utc}'.", file=sys.stderr)
            sys.exit(1)
        return parsed
    if isinstance(now_utc, ju.datetime):
        return now_utc.replace(tzinfo=timezone.utc) if now_utc.tzinfo is None else now_utc.astimezone(timezone.utc)
    return ju.datetime.now(timezone.utc)


def _die_stage6(msg):
    """Print Stage 6 provenance validation error and exit 1."""
    print(f"Error: {msg}", file=sys.stderr)
    sys.exit(1)


def _validate_stage6_probe_window_and_reuse(
    parent_key, comments, norm_fb_reason, norm_quota_probe, norm_probe_conv_id,
    parsed_probe_dt, norm_probe_ts, cb_active, current_utc,
    norm_sonnet_probe=None, norm_opus_probe=None,
):
    """Enforce ATT-10563 / ATT-10789 probe_ts, >5m circuit-breaker, <=60m window, and same-ticket reuse guards."""
    max_cb_sec = ju.STAGE6_CIRCUIT_BREAKER_WINDOW_MINUTES * 60
    if cb_active:
        if norm_fb_reason != "anthropic_upstream_outage":
            _die_stage6(f"--circuit-breaker on '{parent_key}' is only valid with --fallback-reason=anthropic_upstream_outage (use zero-wait fast-path directly for claude_quota_exhausted) (ATT-10563).")
        if not (norm_sonnet_probe or norm_probe_conv_id) or not norm_opus_probe or parsed_probe_dt is None:
            _die_stage6(f"--circuit-breaker on '{parent_key}' requires --sonnet-probe-conv-id, --opus-probe-conv-id, and --probe-ts=<ISO_UTC> citing the originating {ju.STAGE6_OUTAGE_PROBE_STALL_MINUTES}-min parallel probe (ATT-10789).")
    if norm_fb_reason == "anthropic_upstream_outage" and parsed_probe_dt is None:
        _die_stage6(f"Missing --probe-ts=<ISO_UTC> on '{parent_key}' for --fallback-reason=anthropic_upstream_outage (ATT-10789 / Q51-09).")
    if parsed_probe_dt is not None:
        skew_sec = (parsed_probe_dt - current_utc).total_seconds()
        if skew_sec > 300:
            _die_stage6(f"Probe timestamp '{norm_probe_ts}' on '{parent_key}' is in the future relative to UTC now ({skew_sec:.0f}s ahead) (ATT-10563).")
        probe_age_sec = (current_utc - parsed_probe_dt).total_seconds()
        if probe_age_sec > max_cb_sec:
            _die_stage6(f"Stale/expired circuit-breaker probe on '{parent_key}': probe_ts='{norm_probe_ts}' is {probe_age_sec / 60.0:.1f} min old (> {ju.STAGE6_CIRCUIT_BREAKER_WINDOW_MINUTES} min window). Run a fresh {ju.STAGE6_OUTAGE_PROBE_STALL_MINUTES}-min parallel Sonnet+Opus probe (ATT-10563).")
        if norm_fb_reason == "anthropic_upstream_outage" and probe_age_sec > 300 and not cb_active:
            _die_stage6(f"Probe timestamp '{norm_probe_ts}' on '{parent_key}' is {probe_age_sec / 60.0:.1f} min old (> 5 min); --circuit-breaker is required when reusing a <= {ju.STAGE6_CIRCUIT_BREAKER_WINDOW_MINUTES} min probe (ATT-10789 / Q51-09).")

    current_probe_ids = extract_stage6_probe_ids({
        "probe_conv_id": norm_probe_conv_id, "sonnet_probe_conv_id": norm_sonnet_probe,
        "opus_probe_conv_id": norm_opus_probe, "quota_probe": norm_quota_probe,
    })
    reused = set()
    for prior_prov in parse_stage6_provenance_from_comments(comments):
        prior_dt = ju._parse_jira_timestamp_utc(prior_prov.get("probe_ts")) or ju._parse_jira_timestamp_utc(prior_prov.get("comment_created"))
        for pid in extract_stage6_probe_ids(prior_prov):
            if pid not in current_probe_ids:
                continue
            valid_cb_reuse = (
                cb_active and norm_fb_reason == "anthropic_upstream_outage" and parsed_probe_dt is not None
                and prior_dt is not None and -300 <= (current_utc - prior_dt).total_seconds() <= max_cb_sec
                and (parsed_probe_dt - prior_dt).total_seconds() >= -300
            )
            if not valid_cb_reuse:
                reused.add(pid)
    if reused:
        _die_stage6(f"Stale probe reuse detected on '{parent_key}': probe conversation ID(s) {', '.join(sorted(reused))} already cited in a prior verdict on this ticket outside an active <= {ju.STAGE6_CIRCUIT_BREAKER_WINDOW_MINUTES}-min circuit-breaker window. Run a fresh Anthropic probe per verdict (ATT-10105 / ATT-10563).")
    return parsed_probe_dt, norm_probe_ts


def parse_final_review_verdict_cli_args(remaining_argv):
    """Parse CLI flags for final-review-verdict into kwargs dict."""
    val_map = {
        "--bounce-target": "bounce_target", "--vendor": "vendor", "--model": "model",
        "--author-vendor": "author_vendor", "--author-model": "author_model",
        "--fallback-reason": "fallback_reason", "--quota-probe": "quota_probe",
        "--reviewer-conv-id": "reviewer_conv_id", "--plan-model": "plan_model",
        "--probe-conv-id": "probe_conv_id", "--sonnet-probe-conv-id": "sonnet_probe_conv_id",
        "--opus-probe-conv-id": "opus_probe_conv_id", "--probe-ts": "probe_ts",
    }
    out = {
        "parent_key": remaining_argv[1], "verdict_arg": remaining_argv[2], "text_or_file": None,
        "bounce_target": "implementation", "author_vendor": "google",
        "allow_same_vendor_fallback": False, "circuit_breaker": False,
    }
    idx = 3
    while idx < len(remaining_argv):
        arg = remaining_argv[idx]
        if "=" in arg and arg.split("=", 1)[0] in val_map:
            k, v = arg.split("=", 1)
            out[val_map[k]] = v
        elif arg in val_map and idx + 1 < len(remaining_argv):
            out[val_map[arg]] = remaining_argv[idx + 1]
            idx += 1
        elif arg == "--allow-same-vendor-fallback":
            out["allow_same_vendor_fallback"] = True
        elif arg == "--circuit-breaker":
            out["circuit_breaker"] = True
        elif arg.startswith("--circuit-breaker="):
            out["circuit_breaker"] = arg.split("=", 1)[1]
        elif out["text_or_file"] is None and (arg == "-" or not arg.startswith("--")):
            out["text_or_file"] = arg
        idx += 1
    out["text_or_file"] = out["text_or_file"] or ""
    return out


def _find_latest_prior_bounce_dt_for_reviewer(comments, norm_conv_id):
    """Return latest UTC datetime of a prior [FINAL REVIEW (AGENT) — BOUNCE X/5] comment authored by norm_conv_id."""
    if not norm_conv_id:
        return None
    want = norm_conv_id.lower()
    latest = None
    for c in (comments or []):
        body = ju.extract_text_from_comment_body((c or {}).get("body", ""))
        if not body or not ju.FINAL_REVIEW_BOUNCE_RE.search(body):
            continue
        c_dt = ju._parse_jira_timestamp_utc((c or {}).get("created"))
        if c_dt is None:
            continue
        for prov in parse_stage6_provenance_from_comments([c]):
            prov_cid = _sanitize_provenance_token(prov.get("conv_id"), max_len=128)
            if prov_cid and prov_cid.lower() == want and (latest is None or c_dt > latest):
                latest = c_dt
    return latest


def final_review_verdict(
    parent_key,
    verdict_arg,
    text_or_file,
    bounce_target="implementation",
    role="agent2",
    config=None,
    vendor=None,
    model=None,
    author_vendor="google",
    author_model=None,
    allow_same_vendor_fallback=False,
    fallback_reason=None,
    quota_probe=None,
    reviewer_conv_id=None,
    plan_model=None,
    probe_conv_id=None,
    sonnet_probe_conv_id=None,
    opus_probe_conv_id=None,
    probe_ts=None,
    circuit_breaker=False,
    now_utc=None,
    metadata_resolver=None,
    queue_path=None,
    repo_root=None,
    auto_queue_rereview=None,
):
    """
    REQ-PRO-058.2 / REQ-PRO-109.2 / REQ-PRO-109.4 / ATT-9546 / ATT-9902:
    Composite Stage 6 ('Final Review (Agent)') verdict command for the Cold Reviewer (agent2):
    - Strictly rejects execution unless parent is in 'Final Review (Agent)'.
    - Tier A Second-Vendor Provenance (ATT-9546, ATT-9902): requires controlled --vendor (anthropic | google)
      and --model. On 'tier-a' tickets, vendor MUST differ from author_vendor (Anthropic Claude
      for Google Gemini authors) unless --allow-same-vendor-fallback is passed (e.g. Claude weekly
      quota exhausted -> Gemini 4 Neon High fallback, logged explicitly to measure vendor benefit).
      Supports optional verified --quota-probe evidence and agentapi conversation/planModel metadata
      (--reviewer-conv-id, --plan-model) recorded inside [STAGE6-PROVENANCE ...].
    - PASS: Validates structured Pros/Cons, posts [FINAL REVIEW (AGENT) — PASS] + provenance,
      transitions parent ticket from 'Final Review (Agent)' to 'Final Review (Human)', assigns 'human'.
    - BOUNCE: Tracks 5-bounce healing loop back to bounce_target (implementation/analysis/zu erledigen).
      * If bounce_count <= 5: Posts [FINAL REVIEW (AGENT) — BOUNCE X/5], transitions to bounce_target,
        and assigns back to 'agent1'.
      * If bounce_count > 5: Posts [FINAL REVIEW (AGENT) — ESCALATED AFTER 5 BOUNCES], transitions
        parent ticket to 'Final Review (Human)', and assigns to 'human'.
    """
    ju._require_agent2_role(role, "issuing Stage 6 verdicts via final-review-verdict")
    auditor_role = "agent2"
    verdict_norm = (verdict_arg or "").strip().upper()
    if verdict_norm in ("PASS", "I.O.", "IO", "APPROVED", "FREIGABE"):
        is_pass = True
    elif verdict_norm in ("BOUNCE", "REVISION", "REWORK", "FAIL", "N.I.O.", "NIO", "REJECT"):
        is_pass = False
    else:
        print(f"Error: Invalid final review verdict '{verdict_arg}'. Expected PASS or BOUNCE.", file=sys.stderr)
        sys.exit(1)

    try:
        report_text = resolve_text_input(text_or_file).strip()
    except ValueError as err:
        print(f"Error: {err}", file=sys.stderr)
        sys.exit(1)

    is_clean_report, clean_errors = validate_clean_review_text(report_text, context="Stage 6 final-review-verdict")
    if not is_clean_report:
        print(f"Error: Stage 6 final-review-verdict rejected for {parent_key} (ATT-9519):", file=sys.stderr)
        for err in clean_errors:
            print(f"  - {err}", file=sys.stderr)
        sys.exit(1)

    if config is None:
        config = ju.get_config(role=auditor_role)

    issue_url = f"{config['JIRA_URL']}/rest/api/2/issue/{parent_key}?fields=issuetype,status,summary,comment,subtasks,labels,{ju.RISK_TIER_FIELD_ID}"
    issue_info = ju.jira_request(issue_url, role=auditor_role)
    fields_data = issue_info.get("fields", {})
    if fields_data.get("issuetype", {}).get("subtask", False):
        print(f"Error: final-review-verdict operates strictly on parent tickets, not sub-task '{parent_key}'.", file=sys.stderr)
        sys.exit(1)

    # REQ-PRO-109.2 / ATT-8154: Strict Gate 5 prerequisite (no multi-stage auto-advancement past Gate 5)
    current_status = fields_data.get("status", {}).get("name", "").strip().lower()
    if current_status != "final review (agent)":
        print(
            f"Error: Cannot execute final-review-verdict on parent '{parent_key}' in status '{current_status}'. "
            "Parent ticket must strictly be in 'Final Review (Agent)' (REQ-PRO-109.2).",
            file=sys.stderr,
        )
        sys.exit(1)

    # ATT-9546 / ATT-9902: Controlled vendor/model provenance, quota_probe & agentapi planModel metadata
    norm_vendor = (vendor or "").strip().lower() or None
    norm_author_vendor = (author_vendor or "google").strip().lower()
    norm_author_model = _sanitize_provenance_token(author_model, max_len=128) if author_model else None
    norm_model = _sanitize_provenance_token(model, max_len=128) if model else None
    if norm_vendor and norm_vendor not in ju.ALLOWED_STAGE6_VENDORS:
        print(
            f"Error: Unsupported Stage 6 reviewer vendor '{vendor}'. Allowed vendors: {', '.join(ju.ALLOWED_STAGE6_VENDORS)} (ATT-9546).",
            file=sys.stderr,
        )
        sys.exit(1)

    try:
        norm_quota_probe = normalize_stage6_quota_probe(quota_probe)
    except ValueError as err:
        print(f"Error: Invalid --quota-probe input: {err}", file=sys.stderr)
        sys.exit(1)

    norm_conv_id = _sanitize_provenance_token(reviewer_conv_id, max_len=128) if reviewer_conv_id else None
    norm_plan_model = _sanitize_provenance_token(plan_model, max_len=128) if plan_model else None
    norm_probe_conv_id = _sanitize_provenance_token(probe_conv_id, max_len=128) if probe_conv_id else None
    raw_sonnet_probe = _sanitize_provenance_token(sonnet_probe_conv_id, max_len=128) if sonnet_probe_conv_id else None
    if norm_probe_conv_id and raw_sonnet_probe and norm_probe_conv_id != raw_sonnet_probe:
        _die_stage6(f"Conflicting --probe-conv-id ('{norm_probe_conv_id}') and --sonnet-probe-conv-id ('{raw_sonnet_probe}') on '{parent_key}' (ATT-10789).")
    norm_sonnet_probe = raw_sonnet_probe or norm_probe_conv_id
    norm_probe_conv_id = norm_probe_conv_id or norm_sonnet_probe
    norm_opus_probe = _sanitize_provenance_token(opus_probe_conv_id, max_len=128) if opus_probe_conv_id else None
    current_utc = _resolve_utc_timestamp_arg(now_utc)

    if isinstance(circuit_breaker, bool):
        cb_active = circuit_breaker
        norm_cb_token = "true" if circuit_breaker else None
    elif circuit_breaker is not None:
        raw_cb = _sanitize_provenance_token(circuit_breaker, max_len=64)
        cb_active = bool(raw_cb and raw_cb.lower() not in ("false", "0", "none"))
        norm_cb_token = raw_cb if cb_active else None
    else:
        cb_active = False
        norm_cb_token = None

    parsed_probe_dt = None
    norm_probe_ts = None
    if probe_ts is not None and str(probe_ts).strip():
        parsed_probe_dt = ju._parse_jira_timestamp_utc(str(probe_ts).strip())
        if parsed_probe_dt is None:
            print(
                f"Error: Invalid --probe-ts '{probe_ts}' on '{parent_key}'. Expected ISO-8601 UTC timestamp (e.g. 2026-12-14T22:15:00Z).",
                file=sys.stderr,
            )
            sys.exit(1)
        norm_probe_ts = parsed_probe_dt.strftime("%Y-%m-%dT%H:%M:%SZ")
    norm_req_model = None
    comments = issue_info.get("comments") or fields_data.get("comment", {}).get("comments", [])
    ticket_tier = ju.extract_risk_tier(fields_data)

    if not norm_conv_id and ticket_tier != "tier-a" and not (norm_vendor and norm_model):
        actor_meta = ju.resolve_actor_agentapi_metadata(metadata_resolver=metadata_resolver)
        if actor_meta.get("conv_id"):
            actor_vendor = actor_meta.get("vendor")
            if not norm_vendor or not actor_vendor or actor_vendor == norm_vendor:
                norm_conv_id = actor_meta["conv_id"]
                if not norm_plan_model and actor_meta.get("plan_model"):
                    norm_plan_model = actor_meta["plan_model"]
                if actor_meta.get("requested_model"):
                    norm_req_model = actor_meta["requested_model"]
                if not norm_model and actor_meta.get("model"):
                    norm_model = _sanitize_provenance_token(actor_meta["model"], max_len=128)
                if not norm_vendor and actor_vendor:
                    norm_vendor = actor_vendor

    resolved_conv_created_at = None
    if norm_conv_id:
        resolver_fn = metadata_resolver or ju.resolve_agentapi_conversation_provenance
        resolved_meta = resolver_fn(norm_conv_id) or {}
        if resolved_meta.get("plan_model"):
            norm_plan_model = _sanitize_provenance_token(resolved_meta["plan_model"], max_len=128)
        if resolved_meta.get("requested_model"):
            norm_req_model = _sanitize_provenance_token(resolved_meta["requested_model"], max_len=128)
        resolved_conv_created_at = resolved_meta.get("created_at") or resolved_meta.get("createdAt") or resolved_meta.get("createdTime")

    if not norm_vendor and norm_model:
        inferred_v = infer_vendor_for_model(norm_model)
        if inferred_v in ju.ALLOWED_STAGE6_VENDORS:
            norm_vendor = inferred_v

    all_canonical_models = ju.CANONICAL_STAGE6_MODELS["anthropic"] | ju.CANONICAL_STAGE6_MODELS["google"]
    if norm_model and norm_model not in all_canonical_models:
        _die_stage6(f"Non-canonical Stage 6 --model '{model}' on {parent_key}. Allowed: {', '.join(sorted(all_canonical_models))} (ATT-10789 / Q51-09).")
    if norm_model and norm_vendor in ju.CANONICAL_STAGE6_MODELS and norm_model not in ju.CANONICAL_STAGE6_MODELS[norm_vendor]:
        _die_stage6(f"Stage 6 --model '{norm_model}' does not match --vendor '{norm_vendor}' on {parent_key} (ATT-10789).")

    if not norm_author_model:
        actor_records = parse_actor_provenance_from_comments(comments)
        for rec in reversed(actor_records):
            if (rec.get("role") or "").strip().lower() in ("", "agent1") and rec.get("model") not in (None, "", "none", "unspecified"):
                norm_author_model = _sanitize_provenance_token(rec.get("model"), max_len=128)
                break
    if not norm_author_model:
        eff_root = ju._resolve_auto_gate_repo_root(repo_root=repo_root, config=config)
        if eff_root:
            ev_path = os.path.join(eff_root, "docs", "engineering", "test_evidence", "tickets", parent_key, "evidence_summary.json")
            if os.path.isfile(ev_path):
                try:
                    with open(ev_path, "r", encoding="utf-8") as ef:
                        ev_data = json.load(ef) or {}
                    cand_am = str(ev_data.get("author_model") or "").strip()
                    if not cand_am and ev_data.get("author_plan_model") in ju.KNOWN_PLAN_MODEL_METADATA:
                        cand_am = ju.KNOWN_PLAN_MODEL_METADATA[ev_data["author_plan_model"]]["model"]
                    if cand_am and cand_am.lower() not in ("none", "null", "unspecified"):
                        norm_author_model = _sanitize_provenance_token(cand_am, max_len=128)
                except Exception as _exc:
                    _log_swallowed_exception("stage_gates.final_review_verdict:1164", _exc)

    if norm_plan_model and norm_vendor and norm_plan_model in ju.KNOWN_STAGE6_PLAN_MODEL_VENDORS:
        expected_vendor = ju.KNOWN_STAGE6_PLAN_MODEL_VENDORS[norm_plan_model]
        if expected_vendor != norm_vendor:
            print(
                f"Error: Stage 6 provenance mismatch on {parent_key}: planModel '{norm_plan_model}' maps to vendor "
                f"'{expected_vendor}', not claimed vendor '{norm_vendor}' (ATT-9902).",
                file=sys.stderr,
            )
            sys.exit(1)

    norm_fb_reason = None
    if ticket_tier == "tier-a":
        if not norm_vendor or not norm_model:
            _die_stage6(f"Tier A ticket '{parent_key}' requires controlled --vendor ({'|'.join(ju.ALLOWED_STAGE6_VENDORS)}) and --model provenance on final-review-verdict (ATT-9546).")
        if norm_vendor == norm_author_vendor and not allow_same_vendor_fallback:
            _die_stage6(
                f"Tier A ticket '{parent_key}' requires a second-vendor reviewer (vendor '{norm_vendor}' matches author_vendor '{norm_author_vendor}') (ATT-9546).\n"
                f"Use Anthropic Claude (--vendor anthropic --model claude-sonnet-5-5-high or claude-opus-5-5-high), or after probing both Sonnet (M405) & Opus (M402) pass "
                f"--allow-same-vendor-fallback --fallback-reason=<{'|'.join(ju.ALLOWED_STAGE6_FALLBACK_REASONS)}> --quota-probe=... --reviewer-conv-id=... --plan-model=... (ATT-10105)."
            )
        if allow_same_vendor_fallback and norm_vendor == norm_author_vendor:
            norm_fb_reason = (fallback_reason or "").strip().lower()
            if norm_fb_reason not in ju.ALLOWED_STAGE6_FALLBACK_REASONS:
                _die_stage6(f"Tier A same-vendor fallback on '{parent_key}' requires a controlled --fallback-reason in {{{', '.join(ju.ALLOWED_STAGE6_FALLBACK_REASONS)}}}, got {fallback_reason!r} (ATT-10105 / Q49-02).")
            missing_prov = [f for f, v in (("--quota-probe", norm_quota_probe), ("--reviewer-conv-id", norm_conv_id), ("--plan-model", norm_plan_model)) if not v]
            if missing_prov:
                _die_stage6(f"Tier A same-vendor fallback on '{parent_key}' is missing mandatory provenance flag(s): {', '.join(missing_prov)} (ATT-10105 / Q49-02).")
            if norm_fb_reason == "anthropic_upstream_outage":
                if not norm_sonnet_probe or not norm_opus_probe:
                    _die_stage6(f"Tier A anthropic_upstream_outage on '{parent_key}' requires both Sonnet (--sonnet-probe-conv-id or --probe-conv-id) and Opus (--opus-probe-conv-id) probe IDs (ATT-10789 / Q51-02).")
                if _normalize_probe_id(norm_sonnet_probe) == _normalize_probe_id(norm_opus_probe):
                    _die_stage6(f"Sonnet and Opus probe IDs on '{parent_key}' must be distinct conversations (ATT-10789).")
                probe_res_fn = metadata_resolver or ju.resolve_agentapi_conversation_provenance
                rev_dt = ju._parse_jira_timestamp_utc(str(resolved_conv_created_at)) if resolved_conv_created_at else None
                prior_bounce_dt = _find_latest_prior_bounce_dt_for_reviewer(comments, norm_conv_id)
                max_cb_sec = ju.STAGE6_CIRCUIT_BREAKER_WINDOW_MINUTES * 60
                for p_lbl, p_id, exp_pm in (("Sonnet", norm_sonnet_probe, "MODEL_PLACEHOLDER_M405"), ("Opus", norm_opus_probe, "MODEL_PLACEHOLDER_M402")):
                    p_meta = probe_res_fn(p_id) or {}
                    p_pm = _sanitize_provenance_token(p_meta.get("plan_model"), max_len=128) if p_meta.get("plan_model") else None
                    if p_pm and p_pm != exp_pm:
                        _die_stage6(f"{p_lbl} probe '{p_id}' on '{parent_key}' resolved to planModel '{p_pm}', expected '{exp_pm}' (ATT-10789).")
                    if p_meta.get("planner_steps") is not None and int(p_meta["planner_steps"]) != 0:
                        _die_stage6(f"{p_lbl} probe '{p_id}' on '{parent_key}' has {p_meta['planner_steps']} planner steps (expected 0) (ATT-10789).")
                    p_created = p_meta.get("created_at") or p_meta.get("createdAt") or p_meta.get("createdTime")
                    p_dt = ju._parse_jira_timestamp_utc(str(p_created)) if p_created else None
                    if prior_bounce_dt is not None and p_dt is not None and p_dt > prior_bounce_dt:
                        stall_sec = (current_utc - p_dt).total_seconds()
                        if stall_sec < 0:
                            _die_stage6(f"Refreshed {p_lbl} probe '{p_id}' on '{parent_key}' was created in the future relative to UTC now (probe.created_at={p_created}, delta={stall_sec:.1f}s < 0s) (ATT-11028).")
                        if stall_sec < ju.STAGE6_OUTAGE_STALL_THRESHOLD_SECONDS:
                            _die_stage6(f"Refreshed {p_lbl} probe '{p_id}' on '{parent_key}' has not reached {ju.STAGE6_OUTAGE_STALL_THRESHOLD_SECONDS}s stall threshold (probe.created_at={p_created}, elapsed={stall_sec:.1f}s < {ju.STAGE6_OUTAGE_STALL_THRESHOLD_SECONDS}s) (ATT-11028).")
                        if stall_sec > max_cb_sec:
                            _die_stage6(f"Refreshed {p_lbl} probe '{p_id}' on '{parent_key}' expired ({stall_sec / 60.0:.1f} min > {ju.STAGE6_CIRCUIT_BREAKER_WINDOW_MINUTES} min window; probe.created_at={p_created}) (ATT-11028).")
                    elif rev_dt is not None and p_dt is not None:
                        delta_sec = (rev_dt - p_dt).total_seconds()
                        if delta_sec < 0:
                            _die_stage6(
                                f"{p_lbl} probe '{p_id}' on '{parent_key}' was created AFTER reviewer '{norm_conv_id}' "
                                f"(probe.created_at={p_created}, reviewer.created_at={resolved_conv_created_at}, delta={delta_sec:.1f}s < 0s) (ATT-10790 / Q51-03)."
                            )
                        if delta_sec < ju.STAGE6_OUTAGE_STALL_THRESHOLD_SECONDS:
                            _die_stage6(
                                f"Reviewer '{norm_conv_id}' on '{parent_key}' was created before {ju.STAGE6_OUTAGE_STALL_THRESHOLD_SECONDS}s "
                                f"{p_lbl} probe stall threshold (probe '{p_id}' created_at={p_created}, reviewer.created_at={resolved_conv_created_at}, "
                                f"delta={delta_sec:.1f}s < {ju.STAGE6_OUTAGE_STALL_THRESHOLD_SECONDS}s) (ATT-10790 / Q51-03)."
                            )
            for p_id in (norm_sonnet_probe, norm_opus_probe, norm_probe_conv_id):
                if p_id and norm_conv_id and _normalize_probe_id(p_id) == _normalize_probe_id(norm_conv_id):
                    _die_stage6(f"Tier A same-vendor fallback on '{parent_key}' has probe ID equal to --reviewer-conv-id ('{p_id}'). Supply distinct Anthropic probe conversation IDs (ATT-10105 / ATT-10789).")
            parsed_probe_dt, norm_probe_ts = _validate_stage6_probe_window_and_reuse(
                parent_key=parent_key, comments=comments, norm_fb_reason=norm_fb_reason,
                norm_quota_probe=norm_quota_probe, norm_probe_conv_id=norm_probe_conv_id,
                parsed_probe_dt=parsed_probe_dt, norm_probe_ts=norm_probe_ts, cb_active=cb_active,
                current_utc=current_utc, norm_sonnet_probe=norm_sonnet_probe, norm_opus_probe=norm_opus_probe,
            )

    provenance_line = ""
    if (
        norm_vendor
        or norm_model
        or norm_quota_probe
        or norm_conv_id
        or norm_plan_model
        or norm_req_model
        or norm_probe_conv_id
        or norm_sonnet_probe
        or norm_opus_probe
        or norm_probe_ts
        or norm_cb_token
    ):
        independent_str = "true" if (norm_vendor and norm_vendor != norm_author_vendor) else "false"
        if allow_same_vendor_fallback and norm_vendor == norm_author_vendor:
            fb_str = norm_fb_reason or _sanitize_provenance_token(fallback_reason, max_len=128) or "claude_quota_exhausted"
        else:
            fb_str = "none"
        prov_tokens = [
            f"vendor={norm_vendor or 'unspecified'}",
            f"model={norm_model or 'unspecified'}",
            f"author_vendor={norm_author_vendor}",
            f"independent={independent_str}",
            f"fallback={fb_str}",
        ]
        if norm_author_model:
            prov_tokens.append(f"author_model={norm_author_model}")
        if norm_quota_probe:
            prov_tokens.append(f"quota_probe={norm_quota_probe}")
        if norm_probe_conv_id:
            prov_tokens.append(f"probe_conv_id={norm_probe_conv_id}")
        if norm_sonnet_probe:
            prov_tokens.append(f"sonnet_probe_conv_id={norm_sonnet_probe}")
        if norm_opus_probe:
            prov_tokens.append(f"opus_probe_conv_id={norm_opus_probe}")
        if norm_probe_ts:
            prov_tokens.append(f"probe_ts={norm_probe_ts}")
        if norm_cb_token:
            prov_tokens.append(f"circuit_breaker={norm_cb_token}")
        if norm_conv_id:
            prov_tokens.append(f"conv_id={norm_conv_id}")
        if norm_plan_model:
            prov_tokens.append(f"plan_model={norm_plan_model}")
        if norm_req_model:
            prov_tokens.append(f"requested_model={norm_req_model}")
        provenance_line = f"[STAGE6-PROVENANCE {' '.join(prov_tokens)}]\n\n"

    ju.assign_issue(parent_key, auditor_role, role=auditor_role)

    def _maybe_queue_same_vendor_fallback():
        if not (ticket_tier == "tier-a" and norm_vendor == norm_author_vendor and allow_same_vendor_fallback):
            return
        if auto_queue_rereview is not None:
            should_queue = bool(auto_queue_rereview)
        elif queue_path is not None or repo_root is not None:
            should_queue = True
        else:
            should_queue = (config is None) or (
                not hasattr(ju.jira_request, "assert_called")
                and not str((config or {}).get("JIRA_URL", "")).startswith(("https://example.", "https://mock."))
            )
        if not should_queue:
            return
        q_res = ju.append_post_hoc_rereview_queue_row(
            parent_key,
            summary=fields_data.get("summary") or "",
            labels=fields_data.get("labels") or [],
            squash_sha="Pending merge",
            fallback_reason=norm_fb_reason or "fallback",
            probe_conv_id=norm_probe_conv_id,
            opus_probe_conv_id=norm_opus_probe,
            reviewer_conv_id=norm_conv_id,
            plan_model=norm_plan_model,
            queue_path=queue_path,
            repo_root=repo_root,
            stage_in_git=True,
        )
        action = q_res.get("action")
        if action in ("appended", "already_queued"):
            staged_note = ", staged in git" if q_res.get("staged") else ""
            print(
                f"POST_HOC_REREVIEW_QUEUE: {parent_key} ({action}, priority={q_res.get('priority')}{staged_note})."
            )

    if is_pass:
        ju._enforce_auto_gate_before_stage6(
            parent_key,
            fields_data,
            comments,
            action_label="final-review-verdict PASS",
            config=config,
            repo_root=repo_root,
            exit_on_fail=True,
        )
        is_valid_structure, structure_errors = validate_stage6_review_structure(report_text)
        if not is_valid_structure:
            print(
                f"Error: Stage 6 Final Review report failed structured Pros/Cons validation (REQ-PRO-109.4):",
                file=sys.stderr,
            )
            for err in structure_errors:
                print(f"  - {err}", file=sys.stderr)
            print(
                "Every Stage 6 Cold Review report MUST structure either:\n"
                "* *Pros (Was ist gut/gelungen?)*:\n"
                "* *Cons / Auffälligkeiten / Defects Identified (Was ist kritisch/unvollständig?)*:\n"
                "* *Würdest du das freigeben? (Freigabe-Empfehlung)*:\n"
                "or provide a markdown comparison table with >= 2 options.",
                file=sys.stderr,
            )
            sys.exit(1)

        base_body = report_text if ju.FINAL_REVIEW_PASS_TAG in report_text else f"{ju.FINAL_REVIEW_PASS_TAG}\n\n{report_text}"
        comment_body = f"{provenance_line}{base_body}" if provenance_line else base_body
        ju.add_comment(parent_key, comment_body, role=auditor_role)
        trans_kwargs = {"role": auditor_role, "inject_context": False}
        if repo_root is not None:
            trans_kwargs["repo_root"] = repo_root
        ju.transition_issue(parent_key, "final review (human)", **trans_kwargs)
        ju.assign_issue(parent_key, "human", role=auditor_role)
        _maybe_queue_same_vendor_fallback()
        print(f"FINAL_REVIEW_VERDICT: PASS recorded on {parent_key} by {auditor_role} (moved to Final Review (Human), assigned to human).")
        return "PASS"

    comments = issue_info.get("comments") or fields_data.get("comment", {}).get("comments", [])
    prior_bounces = count_final_review_bounces(comments)
    next_bounce = prior_bounces + 1

    if next_bounce <= ju.MAX_STAGE6_BOUNCES:
        bounce_tag = f"[FINAL REVIEW (AGENT) — BOUNCE {next_bounce}/{ju.MAX_STAGE6_BOUNCES}]"
        base_body = report_text if bounce_tag in report_text else f"{bounce_tag}\n\n{report_text}"
        comment_body = f"{provenance_line}{base_body}" if provenance_line else base_body
        ju.add_comment(parent_key, comment_body, role=auditor_role)

        norm_bounce_target = (bounce_target or "implementation").strip().lower()
        if norm_bounce_target in ("4", "stage4", "stage 4", "impl", "implementation", "zurück zur implementierung", "revision", "rework"):
            ju.transition_issue(parent_key, "implementation", role=auditor_role, inject_context=False)
            resolved_target = "Implementation"
        elif norm_bounce_target in ("todo", "zu erledigen", "start", "zurück zum start"):
            ju.transition_issue(parent_key, "zu erledigen", role=auditor_role, inject_context=False)
            resolved_target = "Zu erledigen"
        elif norm_bounce_target in ("1", "stage1", "stage 1", "analysis"):
            ju.transition_issue(parent_key, "zu erledigen", role=auditor_role, inject_context=False)
            ju.transition_issue(parent_key, "analysis", role=auditor_role, inject_context=False)
            resolved_target = "Analysis"
        else:
            ju.transition_issue(parent_key, norm_bounce_target, role=auditor_role, inject_context=False)
            resolved_target = bounce_target

        # Reopen target + downstream stage subtasks if Jira exposes outgoing reopen transitions (REQ-PRO-125.3)
        bounce_stage_ids = ju._resolve_bounce_stage_ids(norm_bounce_target)
        for st in (fields_data.get("subtasks") or []):
            st_key = st.get("key")
            st_fields = st.get("fields") or {}
            st_sum = (st_fields.get("summary") or "").strip()
            st_stat = ((st_fields.get("status") or {}).get("name") or "").strip().lower()
            if not st_key or st_stat not in ju.CLOSED_SUBTASK_STATUSES:
                continue
            matched_stage = any(
                re.search(ju.STAGE_SPECS[sid]["pattern"], st_sum, re.IGNORECASE)
                for sid in bounce_stage_ids
                if sid in ju.STAGE_SPECS
            )
            if not matched_stage:
                continue
            reopen_t = ju._find_subtask_transition(st_key, ju.REOPEN_TARGET_STATUSES, config, role=auditor_role)
            if reopen_t:
                try:
                    t_url = f"{config['JIRA_URL']}/rest/api/3/issue/{st_key}/transitions"
                    ju.jira_request(t_url, method="POST", payload={"transition": {"id": reopen_t["id"]}}, role=auditor_role)
                    ju.assign_issue(st_key, "agent1", role=auditor_role)
                    print(f"[BOUNCE] Reopened subtask {st_key} ({st_sum}) for healing.", file=sys.stderr)
                except Exception as e:
                    print(f"[BOUNCE] Notice: Could not reopen subtask {st_key}: {e}", file=sys.stderr)
            else:
                print(
                    f"[BOUNCE] Subtask {st_key} in '{st_stat}' has no reopen transition; "
                    "submit-stage will create a numbered bounce subtask if healed.",
                    file=sys.stderr,
                )

        ju.assign_issue(parent_key, "agent1", role=auditor_role)
        print(f"FINAL_REVIEW_VERDICT: BOUNCE {next_bounce}/{ju.MAX_STAGE6_BOUNCES} recorded on {parent_key} by {auditor_role} (returned to {resolved_target}, assigned to agent1).")
        return f"BOUNCE_{next_bounce}"
    else:
        base_body = report_text if ju.FINAL_REVIEW_ESCALATED_TAG in report_text else f"{ju.FINAL_REVIEW_ESCALATED_TAG}\n\n{report_text}"
        comment_body = f"{provenance_line}{base_body}" if provenance_line else base_body
        ju.add_comment(parent_key, comment_body, role=auditor_role)
        ju.transition_issue(parent_key, "final review (human)", role=auditor_role, inject_context=False)
        ju.assign_issue(parent_key, "human", role=auditor_role)
        _maybe_queue_same_vendor_fallback()
        print(f"FINAL_REVIEW_VERDICT: ESCALATED AFTER {ju.MAX_STAGE6_BOUNCES} BOUNCES on {parent_key} by {auditor_role} (moved to Final Review (Human), assigned to human).")
        return "ESCALATED"


