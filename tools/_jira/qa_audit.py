"""Modularized Jira subsystem `qa_audit` behind `tools/jira_util.py`."""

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

def extract_text_from_description(desc):
    """Safely extracts plain text from string, Atlassian Document Format (ADF) dict, or None (REQ-PRO-091.6)."""
    if not desc:
        return ""
    if isinstance(desc, str):
        return desc
    if isinstance(desc, dict):
        texts = []
        def walk(node):
            if isinstance(node, dict):
                if node.get("type") == "text" and "text" in node:
                    texts.append(str(node["text"]))
                for v in node.values():
                    walk(v)
            elif isinstance(node, list):
                for item in node:
                    walk(item)
        walk(desc)
        return " ".join(texts)
    return str(desc)


def _is_sup9_non_code_resolution(item):
    """Return (is_sup9_non_code, matched_labels) if ticket carries an explicit SUP.9 non-code resolution label."""
    fields = (item or {}).get("fields") or {}
    raw_labels = fields.get("labels") or []
    norm_labels = [str(l).strip().lower() for l in raw_labels if str(l).strip()]
    matched = [lbl for lbl in norm_labels if lbl in ju.NON_FIX_RESOLUTION_LABELS]
    return bool(matched), matched


ALLOWED_QA_VENDORS = ("anthropic", "google", "human")


def resolve_qa_audit_provenance(config=None, model=None, vendor=None, author_vendor="google"):
    """
    Resolve controlled QA audit provenance and truthful credential isolation status (ATT-9517 / SUP.1.BP1).
    Never fabricates an independence claim when dedicated JIRA_QA_USER/JIRA_QA_TOKEN credentials are absent
    or when the auditor vendor matches the producing vendor.
    """
    cfg = config if isinstance(config, dict) else {}
    qa_user = (cfg.get("JIRA_QA_USER") or "").strip()
    qa_token = (cfg.get("JIRA_QA_TOKEN") or "").strip()
    auth_type = (cfg.get("JIRA_AUTH_TYPE") or "").strip().lower()
    has_qa_creds = bool((qa_user and qa_token) or (qa_token and (ju.is_datacenter(cfg) or auth_type == "bearer")))

    if has_qa_creds:
        is_sep, sep_err = ju.validate_account_separation(cfg)
        if is_sep:
            account_provisioning = "Dedicated QA account"
            account_isolation = "Dedicated QA account (JIRA_QA_USER provisioned, distinct from agent1/agent2/coordinator)"
            is_account_isolated = True
        else:
            account_provisioning = "Shared credential conflict (JIRA_QA_* overlaps agent2)"
            account_isolation = f"Not isolated ({sep_err})"
            is_account_isolated = False
    else:
        account_provisioning = "Provisional fallback credential (pending PO JIRA_QA_USER provisioning)"
        account_isolation = "Provisional fallback credential (pending PO JIRA_QA_USER provisioning; authenticates via JIRA_AGENT2_*)"
        is_account_isolated = False

    norm_vendor = vendor.strip().lower() if vendor and str(vendor).strip() else "unspecified"
    if norm_vendor != "unspecified" and norm_vendor not in ALLOWED_QA_VENDORS:
        raise ValueError(
            f"Unsupported QA auditor vendor '{vendor}'. Allowed vendors: {', '.join(ALLOWED_QA_VENDORS)}."
        )
    norm_model = ju._sanitize_provenance_token(model, max_len=128) if model and str(model).strip() else "unspecified"
    norm_author_vendor = (author_vendor or "google").strip().lower()

    if is_account_isolated and norm_vendor != "unspecified" and norm_vendor != norm_author_vendor:
        independence_status = (
            f"Independent (dedicated QA account + cross-vendor '{norm_vendor}' vs author '{norm_author_vendor}')"
        )
    elif is_account_isolated and norm_vendor == norm_author_vendor:
        independence_status = (
            f"Account-isolated only (dedicated QA account; same vendor '{norm_vendor}' as author '{norm_author_vendor}')"
        )
    elif is_account_isolated:
        independence_status = "Account-isolated only (dedicated QA account; auditor vendor unspecified)"
    elif norm_vendor != "unspecified" and norm_vendor != norm_author_vendor:
        independence_status = (
            f"Cross-vendor only (vendor='{norm_vendor}' vs author='{norm_author_vendor}'; {account_provisioning})"
        )
    else:
        independence_status = (
            f"Not fully independent ({account_provisioning}; vendor={norm_vendor}, author_vendor={norm_author_vendor})"
        )

    return {
        "account_provisioning": account_provisioning,
        "account_isolation": account_isolation,
        "is_account_isolated": is_account_isolated,
        "model": norm_model,
        "vendor": norm_vendor,
        "author_vendor": norm_author_vendor,
        "independence_status": independence_status,
    }


def _format_qa_tier_deliverable_and_gate_lines(ticket_key, ticket_tier, deliv_pass, gate_pass, deliv_details=None, auto_escalated_origin=None):
    """Return tier-aware Deliverable and Stage Lifecycle checklist strings for QA audit reports (ATT-9517 / KW48 E-01)."""
    has_combined = isinstance(deliv_details, dict) and bool(deliv_details.get("combined_ticket_doc"))
    if ticket_tier == "tier-a":
        origin = auto_escalated_origin or (
            "tier-c" if (isinstance(deliv_details, dict) and deliv_details.get("tier_c_fast_lane"))
            else ("tier-b" if has_combined else None)
        )
        if origin in ("tier-b", "tier-c"):
            if origin == "tier-c":
                deliv_str = "PASS (tier-a auto-escalated from tier-c fast lane: zero stage deliverables required)" if deliv_pass else "FAIL (tier-a auto-escalated from tier-c: unexpected deliverable check failure)"
            else:
                deliv_str = (f"PASS (tier-a auto-escalated from tier-b: combined docs/engineering/tickets/{ticket_key}.md verified)" if has_combined else "PASS (tier-a auto-escalated from tier-b: legacy 4-stage deliverables verified)") if deliv_pass else f"FAIL (tier-a auto-escalated from tier-b: missing combined docs/engineering/tickets/{ticket_key}.md)"
            gate_str = f"PASS (tier-a auto-escalated from {origin}: auto_gate + Stage 6 verified; Gate 3 subtask not required)" if gate_pass else f"FAIL (tier-a auto-escalated from {origin}: incomplete auto_gate or Stage 6 progression)"
        else:
            deliv_str = "PASS (tier-a: analysis, test_spec, plan, walkthrough in docs/engineering/)" if deliv_pass else "FAIL (tier-a: missing stage deliverables in docs/engineering/)"
            gate_str = "PASS (tier-a: Gate 3 plan subtask + auto_gate + Stage 6 verified)" if gate_pass else "FAIL (tier-a: incomplete Gate 3, auto_gate, or Stage 6 progression)"
    elif ticket_tier == "tier-b":
        deliv_str = (f"PASS (tier-b: combined docs/engineering/tickets/{ticket_key}.md verified)" if has_combined else "PASS (tier-b: legacy 4-stage deliverables in docs/engineering/ verified)") if deliv_pass else f"FAIL (tier-b: missing combined docs/engineering/tickets/{ticket_key}.md)"
        gate_str = "PASS (tier-b: auto_gate + Stage 6 verified; Gate 1-5 subtasks retired per ATT-9543)" if gate_pass else "FAIL (tier-b: incomplete auto_gate or Stage 6 progression)"
    elif ticket_tier == "tier-c":
        deliv_str = "PASS (tier-c fast lane: zero stage deliverables required per ATT-9542)" if deliv_pass else "FAIL (tier-c: unexpected deliverable check failure)"
        gate_str = "PASS (tier-c fast lane: auto_gate + Stage 6 verified; Gate 1-5 subtasks retired)" if gate_pass else "FAIL (tier-c: incomplete auto_gate or Stage 6 progression)"
    else:
        deliv_str = (f"PASS (combined docs/engineering/tickets/{ticket_key}.md verified)" if has_combined else "PASS (analysis, specs, plan, walkthrough in docs/engineering/)") if deliv_pass else "FAIL (missing stage deliverables)"
        gate_str = "PASS (sequential subtask progression verified)" if gate_pass else "FAIL (incomplete gate progression)"
    return deliv_str, gate_str


def format_qa_audit_markdown(sprint_info, audit_results, overall_compliant, auditor_role="qa", total_tickets=None, random_seed=None, provenance=None, sample_rate=0.10, is_weekly=False):
    import datetime
    date_str = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d")
    s_id = sprint_info.get("id")
    s_name = sprint_info.get("name")
    verdict_str = "COMPLIANT" if overall_compliant else "NON-COMPLIANT"
    compliant_count = sum(1 for r in audit_results if r["compliant"])
    total_sampled = len(audit_results)
    if total_tickets is None:
        total_tickets = total_sampled

    prov = provenance if isinstance(provenance, dict) else resolve_qa_audit_provenance({})

    sampled_keys = [r["key"] for r in audit_results]
    sampled_keys_str = ", ".join(sampled_keys) if sampled_keys else ("N/A (0 merged tickets in week)" if is_weekly else "N/A (0 merged tickets in sprint)")
    pct_int = int(round(float(sample_rate) * 100))
    if total_tickets == 0 and total_sampled == 0:
        sample_size_str = "0 / 0 merged tickets (N/A (0 merged tickets in sprint))"
        compliant_summary_str = "0 / 0 (N/A)"
    elif total_tickets < 2:
        sample_size_str = f"{total_sampled} / {total_tickets} merged ticket (all merged tickets audited)"
        compliant_summary_str = f"{compliant_count} / {total_sampled}"
    else:
        qual = "stratified " if is_weekly else ""
        sample_size_str = f"{total_sampled} / {total_tickets} tickets (>= {pct_int}% {qual}dynamic threshold enforced)"
        compliant_summary_str = f"{compliant_count} / {total_sampled}"

    title_line = f"# Weekly QA Process-Compliance Audit: {s_name}" if is_weekly else f"# Sprint QA Process-Compliance Audit: Sprint {s_name} (ID: {s_id})"
    lines = [
        title_line,
        "",
        f"**Date**: {date_str}  ",
        f"**Auditor Role**: `{auditor_role}`  ",
        f"**Account Provisioning**: {prov['account_provisioning']}  ",
        f"**Account Isolation**: {prov['account_isolation']}  ",
        f"**Model**: `{prov['model']}`  ",
        f"**Vendor**: `{prov['vendor']}`  ",
        f"**Independence Status**: {prov['independence_status']}  ",
        f"**Sampled Tickets**: {sampled_keys_str}  ",
    ]
    if random_seed is not None:
        lines.append(f"**Random Seed**: `{random_seed}`  ")
    lines.extend([
        f"**Overall Process Verdict**: **{verdict_str}**  ",
        "",
        "---",
        "",
        "## 1. Executive Summary",
        "",
        f"Under ASPICE 4.0 SUP.1 (Quality Assurance, SUP.1.BP1/BP4/BP5) and GP 2.2 (Process Evidence), this audit evaluates process adherence for sampled merged tickets. A sample of {sample_size_str} was audited across 6 core ASPICE process criteria (Lifecycle Deliverables, Stage Subtask Progression, 4-Augen Role Separation, Living Documentation Parity, Commit Hygiene, and PO Approval Changelog Provenance).",
        "",
        "| Metric | Value |",
        "| :--- | :--- |",
        f"| **Sprint** | {s_name} (ID: {s_id}) |",
        f"| **Sample Size** | {sample_size_str} |",
    ])
    if random_seed is not None:
        lines.append(f"| **Random Seed** | `{random_seed}` |")
    lines.append(f"| **Sampled Keys** | {sampled_keys_str} |")
    lines.extend([
        f"| **Compliant Tickets** | {compliant_summary_str} |",
        f"| **Overall Process Verdict** | **{verdict_str}** |",
        "",
        "---",
        "",
        "## 2. Sampled Tickets Audit Matrix",
        "",
        "| Ticket | Summary | Deliverables | Gate Sequence | 4-Augen Role Sep | Living Docs Parity | Commit Hygiene | PO Approval | Compliance Verdict |",
        "| :--- | :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: |",
    ])

    if not audit_results:
        lines.append("| N/A | N/A (0 merged tickets in sprint) | N/A | N/A | N/A | N/A | N/A | N/A | COMPLIANT |")
    else:
        for r in audit_results:
            k = r["key"]
            sm = r["summary"][:40] + ("..." if len(r["summary"]) > 40 else "")
            sup9 = r.get("sup9_non_code", False)
            d = "N/A" if sup9 else ("PASS" if r["deliv_pass"] else "FAIL")
            g = "N/A" if sup9 else ("PASS" if r["gate_pass"] else "FAIL")
            rs = "N/A" if sup9 else ("PASS" if r["role_sep_pass"] else "FAIL")
            ld = "N/A" if sup9 else ("PASS" if r["living_doc_pass"] else "FAIL")
            ch = "N/A" if sup9 else ("PASS" if r["commit_pass"] else "FAIL")
            po = "PASS" if r.get("po_approval_pass", True) else "FAIL"
            v = "COMPLIANT" if r["compliant"] else "NON-COMPLIANT"
            lines.append(f"| {k} | {sm} | {d} | {g} | {rs} | {ld} | {ch} | {po} | {v} |")

    lines.extend([
        "",
        "---",
        "",
        "## 3. Granular Checklist Findings",
        "",
    ])

    if not audit_results:
        lines.extend([
            "* **N/A (0 merged tickets in sprint)**: Zero post-Stage-6 merged tickets present in sprint; unmerged WIP and Final Review (Agent) tickets excluded (REQ-PRO-134).",
            "",
        ])
    else:
        for r in audit_results:
            k = r["key"]
            sm = r["summary"]
            v = "COMPLIANT" if r["compliant"] else "NON-COMPLIANT"
            if r.get("sup9_non_code"):
                sup9_lbls = ", ".join(r.get("sup9_labels") or []) or "SUP.9 non-code"
                na_txt = f"N/A (SUP.9 non-code resolution: {sup9_lbls})"
                lines.extend([
                    f"### Ticket: {k} - {sm}",
                    f"* **Process Verdict**: **{v}**",
                    f"* **1. Lifecycle Deliverables**: {na_txt}",
                    f"* **2. Stage Subtask Lifecycle**: {na_txt}",
                    f"* **3. 4-Augen-Prinzip & Role Separation**: {na_txt}",
                    f"* **4. Living Documentation Parity**: {na_txt}",
                    f"* **5. Commit Hygiene**: {na_txt}",
                    f"* **6. PO Approval & Provenance**: {'PASS (' + r.get('po_reason', 'verified') + ')' if r.get('po_approval_pass', True) else 'FAIL (' + r.get('po_reason', 'missing PO approval') + ')'}",
                    "",
                ])
            else:
                deliv_line, gate_line = _format_qa_tier_deliverable_and_gate_lines(
                    k,
                    r.get("tier"),
                    r["deliv_pass"],
                    r["gate_pass"],
                    deliv_details=r.get("deliv_details"),
                    auto_escalated_origin=r.get("auto_escalated_origin"),
                )
                lines.extend([
                    f"### Ticket: {k} - {sm}",
                    f"* **Process Verdict**: **{v}**",
                    f"* **1. Lifecycle Deliverables**: {deliv_line}",
                    f"* **2. Stage Subtask Lifecycle**: {gate_line}",
                    f"* **3. 4-Augen-Prinzip & Role Separation**: {'PASS (distinct submitter vs auditor verified)' if r['role_sep_pass'] else 'FAIL (role separation violation)'}",
                    f"* **4. Living Documentation Parity**: {'PASS (requirements mapped & synchronized)' if r['living_doc_pass'] else 'FAIL (living doc disparity)'}",
                    f"* **5. Commit Hygiene**: {'PASS (squashed commit on sprint branch)' if r['commit_pass'] else 'FAIL (commit hygiene issue)'}",
                    f"* **6. PO Approval & Provenance**: {'PASS (' + r.get('po_reason', 'verified') + ')' if r.get('po_approval_pass', True) else 'FAIL (' + r.get('po_reason', 'missing PO approval') + ')'}",
                    "",
                ])

    lines.extend([
        "---",
        "",
        "## 4. Non-Compliance Tracking & Remediation",
        "",
    ])

    if overall_compliant:
        lines.append("Zero CL1/CL2 process non-compliances detected across the audited sample. All tickets adhered strictly to the ASPICE CL2 lifecycle (non-blocking CL3–CL5 observations belong in `Wochen Review & Retro` per Rule 3.5).")
    else:
        lines.append("Hard ASPICE CL1/CL2 process non-compliances detected during sampling (auto-filed per Rule 3.5 CL1/CL2 Pragmatism Filter; non-blocking CL3–CL5 nits logged in `Wochen Review & Retro`). Action items and tracking tickets:")
        for r in audit_results:
            if not r["compliant"]:
                ca_key_str = r.get("corrective_action")
                if not ca_key_str:
                    raise RuntimeError(
                        f"QA audit non-compliant ticket {r['key']} is missing an authentic Jira corrective action ticket (REQ-PRO-118.2)."
                    )
                failed_str = ", ".join(r.get("failed_categories", [])) or "Process deviation"
                lines.append(f"* **{r['key']}**: Process deviation in {failed_str}; Corrective Action Ticket: {ca_key_str}")

    lines.append("")
    return "\n".join(lines)


_QA_CLOSED_SUBTASK_STATUSES = ("erledigt", "done", "closed", "geschlossen", "resolved")


def _classify_qa_verdict_actor(comment, body_text=None):
    """
    Classify the actor of a Jira comment for QA 4-Augen separation checks.
    Prioritizes authentic Jira author metadata (accountId, displayName/name) and
    automated system headers before free-text [ROLE: ...] body tags.
    """
    body = ju.extract_text_from_comment_body(comment.get("body", "")) if body_text is None else body_text
    author = comment.get("author") or {}
    author_acc_id = author.get("accountId") or ""
    author_name = (author.get("displayName") or author.get("name") or "").lower()

    agent1_acc_id = ju.ROLE_ACCOUNT_IDS.get("agent1")
    agent2_acc_id = ju.ROLE_ACCOUNT_IDS.get("agent2")
    qa_acc_id = ju.ROLE_ACCOUNT_IDS.get("qa")

    if author_acc_id and author_acc_id == agent1_acc_id:
        return "agent1"
    if author_acc_id and (author_acc_id == agent2_acc_id or author_acc_id == qa_acc_id):
        return "agent2"
    if "agent1" in author_name or "agent 1" in author_name:
        return "agent1"
    if any(tok in author_name for tok in ("agent2", "agent 2", "reviewer", "auditor", "qa")):
        return "agent2"
    if "[Automated comment by AI Agent 1" in body:
        return "agent1"
    if "[Automated comment by AI Agent 2" in body:
        return "agent2"
    if "[ROLE: agent1]" in body:
        return "agent1"
    if "[ROLE: agent2]" in body or "[ROLE: qa]" in body:
        return "agent2"
    return None


def _is_qa_verdict_comment(body, is_parent=False):
    """Return True if comment body represents a formal gate or Stage 6 review verdict."""
    if not body:
        return False
    stripped = ju._strip_md_wrappers(body)
    body_upper = body.upper()
    # Check explicit Stage 6 / GATE_VERDICT markers first so Stage 6 reviews citing
    # `[auto-gate:...]` evidence (e.g. ATT-10179/ATT-10180) still count as verdicts,
    # and agent1 cannot mask a spoofed verdict by embedding an auto-gate marker.
    if (
        ju.FINAL_REVIEW_PASS_RE.search(stripped)
        or ju.FINAL_REVIEW_BOUNCE_RE.search(stripped)
        or ju.FINAL_REVIEW_ESCALATED_RE.search(stripped)
        or "[STAGE6-PROVENANCE" in body_upper
        or ju._EXPLICIT_GATE_VERDICT_PASS_RE.search(stripped)
        or ju._EXPLICIT_GATE_VERDICT_REV_RE.search(stripped)
    ):
        return True
    if (
        re.search(r"\[auto-gate:[^\]]+\]", body, re.IGNORECASE)
        or "Automated Gate Report" in body
        or "Tier C Fast Lane Submission" in body
    ):
        return False
    if is_parent:
        return bool(
            re.search(
                r"\bGATE[-_\s]*VERDICT\b|\bVERDICT\s*:\s*(?:PASS|APPROVED|FREIGABE|REVISION|REWORK|FAIL)\b",
                stripped,
                re.IGNORECASE,
            )
        )
    if ju.parse_subtask_verdict_from_text(body) in ("PASS", "REVISION"):
        return True
    return bool(
        re.search(r"\bGATE[-_\s]*VERDICT\b|\bGATE\s+[1-5]\b.*\b(?:PASS|REVISION|FREIGABE)\b", stripped, re.IGNORECASE)
    )


def _extract_found_gates(subtasks):
    """Map gate numbers 1..5 to their subtask objects using summary heuristics."""
    found_gates = {}
    for st in subtasks:
        st_summary = st.get("fields", {}).get("summary", "")
        g_num = ju.identify_gate_number(st_summary)
        if not g_num:
            for idx, pat in [
                (1, r"analysis"),
                (2, r"req|spec|test\s*spec"),
                (3, r"plan|design"),
                (4, r"impl"),
                (5, r"test|verif"),
            ]:
                if re.search(pat, st_summary, re.IGNORECASE):
                    g_num = idx
                    break
        if g_num:
            found_gates[g_num] = st
    return found_gates


def _has_subtask_pass(subtask, require_agent2=False):
    """
    Return True when a subtask is in a closed status and its latest verdict comment
    is an explicit PASS (optionally requiring an agent2/qa actor).
    """
    st_status = subtask.get("fields", {}).get("status", {}).get("name", "").lower()
    if st_status not in _QA_CLOSED_SUBTASK_STATUSES:
        return False
    st_comms = subtask.get("comments", []) or subtask.get("fields", {}).get("comment", {}).get("comments", [])
    for c in reversed(st_comms):
        c_body = ju.extract_text_from_comment_body(c.get("body", ""))
        verdict = ju.parse_subtask_verdict_from_text(c_body)
        if verdict is None:
            continue
        if require_agent2 and _classify_qa_verdict_actor(c, body_text=c_body) != "agent2":
            if verdict == "REVISION":
                return False
            continue
        return verdict == "PASS"
    return False


def _has_verified_ticket_evidence_bundle(ticket_key, repo_root):
    """
    Return True if docs/engineering/test_evidence/tickets/<KEY>/ contains a valid
    passing evidence_summary.json and/or a non-empty SHA-256 verified manifest.json.
    """
    if not ticket_key or not repo_root:
        return False
    bundle_dir = os.path.join(repo_root, "docs", "engineering", "test_evidence", "tickets", ticket_key)
    if not os.path.isdir(bundle_dir):
        return False

    summary_path = os.path.join(bundle_dir, "evidence_summary.json")
    manifest_path = os.path.join(bundle_dir, "manifest.json")
    has_summary = os.path.isfile(summary_path)
    has_manifest = os.path.isfile(manifest_path)
    if not has_summary and not has_manifest:
        return False

    if has_summary:
        try:
            with open(summary_path, "r", encoding="utf-8") as f:
                summary_data = json.load(f)
            if not isinstance(summary_data, dict):
                return False
            if summary_data.get("ticket_key") and summary_data.get("ticket_key") != ticket_key:
                return False
            if str(summary_data.get("verdict") or "").strip().upper() != "PASS":
                return False
        except Exception:
            return False

    if has_manifest:
        try:
            with open(manifest_path, "r", encoding="utf-8") as f:
                manifest_data = json.load(f)
            files_map = manifest_data.get("files") if isinstance(manifest_data, dict) else None
            if not isinstance(files_map, dict) or not files_map:
                return False
            bundle_real = os.path.realpath(bundle_dir)
            for rel_path, expected_sha in files_map.items():
                if not isinstance(rel_path, str) or not isinstance(expected_sha, str):
                    return False
                target_real = os.path.realpath(os.path.join(bundle_dir, rel_path))
                if not target_real.startswith(bundle_real + os.sep) or not os.path.isfile(target_real):
                    return False
                h = hashlib.sha256()
                with open(target_real, "rb") as tf:
                    for chunk in iter(lambda: tf.read(65536), b""):
                        h.update(chunk)
                if h.hexdigest() != expected_sha:
                    return False
        except Exception:
            return False

    junit_summary_path = os.path.join(bundle_dir, "junit_summary.json")
    has_full_bundle = os.path.isfile(junit_summary_path) or (
        has_manifest and isinstance(manifest_data, dict) and bool(manifest_data.get("commit_sha"))
    )
    if has_full_bundle and ju._gov_verify_ticket_evidence_bundle is not None:
        ok, _ = ju._gov_verify_ticket_evidence_bundle(ticket_key, repo_root=repo_root)
        return ok

    return True


_CONTROL_PLANE_CANONICAL_PATHS = frozenset({"tools/auto_gate.py", "tools/po_weekly_session.py", "tools/verify_requirement_governance.py", ".agents/rules/aspice_governance.md", "tools/jira_util.py"})
_AUTO_ESC_COMMENT_RE = re.compile(r"Risk tier escalated:\s*`?(tier-[bc])`?\s*->\s*`?tier-a`?", re.IGNORECASE)
_AUTO_ESC_PROVENANCE_TOKENS = ("att-10509", "auto-classification", "control-plane")


def _resolve_auto_escalated_origin_tier(ticket_key, repo_root=None, parent_comments=None):
    """Return authentic original_risk_tier ('tier-b'|'tier-c') only with SHA-256 verified bundle, canonical control_plane_matches, and escalation provenance (ATT-10509)."""
    if not (repo_root and ticket_key):
        return None
    bdir = os.path.join(repo_root, "docs", "engineering", "test_evidence", "tickets", ticket_key)
    ev_path, mf_path = os.path.join(bdir, "evidence_summary.json"), os.path.join(bdir, "manifest.json")
    if not (os.path.isfile(ev_path) and os.path.isfile(mf_path) and _has_verified_ticket_evidence_bundle(ticket_key, repo_root)):
        return None
    try:
        with open(mf_path, "r", encoding="utf-8") as mf, open(ev_path, "r", encoding="utf-8") as fh:
            if "evidence_summary.json" not in ((json.load(mf) or {}).get("files") or {}):
                return None
            data = json.load(fh) or {}
    except Exception:
        return None
    orig = str(data.get("original_risk_tier") or "").strip().lower()
    cp = data.get("control_plane_matches")
    if not (data.get("auto_escalated_to_tier_a") and data.get("ticket_key") == ticket_key and orig in ("tier-b", "tier-c") and isinstance(cp, list) and cp and all(isinstance(p, str) and p.strip() in _CONTROL_PLANE_CANONICAL_PATHS for p in cp)):
        return None
    log_path = os.path.join(repo_root, ju.TIER_CHANGES_REL_PATH)
    if os.path.isfile(log_path):
        saw, log_orig = False, None
        try:
            with open(log_path, "r", encoding="utf-8", errors="replace") as lf:
                for raw in lf:
                    rec = json.loads(raw) if raw.strip() else None
                    if not isinstance(rec, dict) or rec.get("issue_key") != ticket_key:
                        continue
                    saw, nt, pt = True, str(rec.get("new_tier") or "").strip().lower(), str(rec.get("previous_tier") or "").strip().lower()
                    if nt == "tier-a":
                        log_orig = pt if (str(rec.get("action") or "").lower() == "escalate" and pt in ("tier-b", "tier-c") and any(k in str(rec.get("reason") or "").lower() for k in _AUTO_ESC_PROVENANCE_TOKENS)) else None
                    elif nt in ("tier-b", "tier-c"):
                        log_orig = None
        except Exception:
            return None
        if saw:
            return orig if (log_orig in ("tier-b", "tier-c") and ju.RISK_TIER_RANK[orig] >= ju.RISK_TIER_RANK[log_orig]) else None
    for c in (parent_comments or ()):
        body = ju.extract_text_from_comment_body(c.get("body", "")) if isinstance(c, dict) else str(c or "")
        m = _AUTO_ESC_COMMENT_RE.search(body)
        if m and any(k in body.lower() for k in _AUTO_ESC_PROVENANCE_TOKENS) and ju.RISK_TIER_RANK[orig] >= ju.RISK_TIER_RANK[m.group(1).lower()]:
            return orig
    return None


def _evaluate_qa_gate_progression(ticket_tier, key, subtasks, parent_comments, repo_root=None):
    """
    Evaluate QA Dimension 2 (Stage Subtask Lifecycle Progression) across Lean AAA v2
    (tier-a Gate 3 + auto-gate/evidence-bundle + Stage 6 PASS,
    tier-b auto-gate/evidence-bundle + Stage 6 PASS,
    tier-c auto-gate/evidence-bundle + Stage 6 PASS) and legacy 5-subtask tickets.
    """
    has_auto_gate_or_bundle, _, _ = ju._evaluate_auto_gate_status(key, parent_comments, repo_root=repo_root)
    has_stage6_pass = any(
        ju.FINAL_REVIEW_PASS_RE.search(c_body) and _classify_qa_verdict_actor(c, body_text=c_body) == "agent2"
        for c in parent_comments
        for c_body in (ju.extract_text_from_comment_body(c.get("body", "")),)
    )

    if ticket_tier == "tier-c":
        return has_auto_gate_or_bundle and has_stage6_pass
    if ticket_tier == "tier-b":
        if has_auto_gate_or_bundle and has_stage6_pass:
            return True
    if ticket_tier == "tier-a" and _resolve_auto_escalated_origin_tier(key, repo_root=repo_root, parent_comments=parent_comments) in ("tier-b", "tier-c"):
        return has_auto_gate_or_bundle and has_stage6_pass

    found_gates = _extract_found_gates(subtasks)
    if (
        ticket_tier == "tier-a"
        and 3 in found_gates
        and _has_subtask_pass(found_gates[3], require_agent2=True)
        and has_auto_gate_or_bundle
        and has_stage6_pass
    ):
        return True

    expected_stages = {1, 2, 3, 4, 5}
    if expected_stages.issubset(found_gates.keys()):
        return all(_has_subtask_pass(found_gates[g_num], require_agent2=False) for g_num in expected_stages)
    if len(subtasks) >= 5:
        return all(_has_subtask_pass(st, require_agent2=False) for st in subtasks)
    return False


def _evaluate_qa_role_separation(subtasks, parent_comments):
    """
    Evaluate QA Dimension 3 (4-Augen-Prinzip & Role Separation) across both subtask
    gate comments and parent Stage 6 Cold Review comments.
    """
    agent2_verdicts_count = 0
    agent1_violations_count = 0

    comment_sources = [
        (st.get("comments", []) or st.get("fields", {}).get("comment", {}).get("comments", []), False)
        for st in subtasks
    ]
    comment_sources.append((parent_comments, True))

    for comments, is_parent in comment_sources:
        for c in comments:
            body = ju.extract_text_from_comment_body(c.get("body", ""))
            if not _is_qa_verdict_comment(body, is_parent=is_parent):
                continue
            actor = _classify_qa_verdict_actor(c, body_text=body)
            if actor == "agent1":
                agent1_violations_count += 1
            elif actor == "agent2":
                agent2_verdicts_count += 1

    return agent1_violations_count == 0 and agent2_verdicts_count > 0


_CONCRETE_REQ_ID_RE = re.compile(r"(?<![A-Za-z0-9_-])REQ-[A-Z][A-Z0-9_]*-\d+(?![A-Za-z0-9_-])")
_WILDCARD_REQ_RE = re.compile(r"(?<![A-Za-z0-9_*-])REQ-[A-Za-z0-9_.-]*(?<!\d)\*(?!\*)")


def extract_concrete_req_ids(text):
    """Extract concrete REQ-<DOMAIN>-<DIGITS> IDs while ignoring wildcards and placeholders.

    Prevents placeholder tokens such as REQ-FIL-xxx (which previously truncated to 'REQ-FIL-'),
    REQ-FIL-XXX, REQ-XXX, REQ-TRK-00x, REQ-FIL-*, REQ-FIL-059.*, or prefixes like
    DOC-REQ-TRK-P3 from producing false-positive Living Documentation Parity failures in
    qa-audit (ATT-9888), while preserving Markdown/Jira bold & italic concrete IDs
    (*REQ-*, **REQ-**, **REQ-A / REQ-B**, **Amended by REQ-X**, *Amended by REQ-X*).
    """
    cleaned = _WILDCARD_REQ_RE.sub("", text or "")
    return set(_CONCRETE_REQ_ID_RE.findall(cleaned))


def qa_audit(
    sprint_arg=None, sample_size=None, out_path=None, role="qa", as_role=None,
    repo_root=None, seed=None, allow_detached=False, model=None, vendor=None,
    author_vendor="google", weekly=None, sample_rate=None,
):
    """
    REQ-PRO-061.1 / REQ-PRO-091 / REQ-PRO-177.3:
    Per-sprint (>= 10%) or weekly (--weekly YYYY-KWww, stratified >= 5% -> weekly_audit_<YYYY>_<KWww>.md)
    ASPICE SUP.1 QA process-compliance audit. Strictly requires --as qa.
    """
    if as_role:
        role = as_role
    if (role or "").strip().lower() != "qa":
        raise ValueError(
            f"Error: Auditor role cannot be '{role}'. "
            "Under ASPICE SUP.1.BP1 (ATT-9517, REQ-PRO-091), QA audit must be performed strictly by the dedicated 'qa' role (--as qa); 'agent1', 'agent2', and 'coordinator' are prohibited."
        )
    role = "qa"
    if repo_root is None:
        repo_root = os.getcwd()

    early_head = ju._check_git_repo_head_state(repo_root, sprint_name=None)
    if early_head["is_detached"]:
        if not allow_detached:
            raise ValueError(
                f"Error: Refusing qa-audit in '{repo_root}': {'; '.join(early_head['warnings'])} "
                "Checkout the target sprint branch (or pass --repo-root <DIR> / --allow-detached to override)."
            )
        for w in early_head["warnings"]:
            print(f"Warning: {w}", file=sys.stderr)

    config = ju.get_config(role="qa")
    try:
        provenance_config = ju.get_config(role="qa", strip_other_roles=False)
    except TypeError:
        provenance_config = config
    provenance = resolve_qa_audit_provenance(config=provenance_config, model=model, vendor=vendor, author_vendor=author_vendor)
    base = ju.get_jira_browse_base_url(config)
    boards = ju.jira_request(f"{base}/rest/agile/1.0/board", role=role).get("values", [])
    if not boards:
        print("Error: No Agile board found.", file=sys.stderr)
        sys.exit(1)
    board_id = boards[0]["id"]

    is_weekly_mode = bool(weekly and str(weekly).strip())
    eff_sample_rate = float(sample_rate) if sample_rate is not None else (0.05 if is_weekly_mode else 0.10)
    fields_csv = f"summary,description,status,issuetype,priority,labels,subtasks,comment,{ju.STORY_POINTS_FIELD},{ju.RISK_TIER_FIELD_ID}"
    subtask_comments, parent_issues = {}, []

    def _collect_sprint_parents(sp_id, sp_name):
        sp_issues = ju.fetch_all_sprint_issues(base, sp_id, fields_csv, role=role)
        for i in sp_issues:
            if i.get("fields", {}).get("issuetype", {}).get("subtask", False) and i.get("key"):
                subtask_comments[i["key"]] = i.get("fields", {}).get("comment", {}).get("comments", [])
        found = [
            i for i in sp_issues
            if not i.get("fields", {}).get("issuetype", {}).get("subtask", False)
            and not ju.is_ceremony_retro_ticket(i) and i.get("key") != "ATT-232"
        ]
        if not found and sp_name:
            safe_s = sp_name.replace('"', '\\"')
            lbls = [f"sprint-{safe_s}"] + ([f"sprint-{re.sub(r'\\s+', '_', safe_s)}"] if re.sub(r"\s+", "_", safe_s) != safe_s else [])
            jql = f"project = ATT AND issuetype != Sub-task AND labels in ({', '.join(f'\"{l}\"' for l in lbls)}) ORDER BY key ASC"
            found = [
                i for i in ju.paged_jql_search(jql, fields_csv.split(","), role=role, config=config)
                if not i.get("fields", {}).get("issuetype", {}).get("subtask", False)
                and not ju.is_ceremony_retro_ticket(i) and i.get("key") != "ATT-232"
            ]
        return found

    if is_weekly_mode:
        target_week = ju.resolve_target_iso_week(target_week=str(weekly).strip())
        s_id, s_name = target_week, target_week
        print(f"Conducting Weekly QA process-compliance audit for ISO week '{target_week}'...")
        sprints, start_at = [], 0
        while True:
            page = ju.jira_request(f"{base}/rest/agile/1.0/board/{board_id}/sprint?state=active,closed&startAt={start_at}&maxResults=50", role=role) or {}
            vals = page.get("values", [])
            sprints.extend(vals)
            if page.get("isLast", True) or not vals:
                break
            start_at += len(vals)
        seen_keys = set()
        for sp in sprints:
            if sp.get("id") not in ju.PROTECTED_PSEUDO_SPRINT_IDS and ju._extract_sprint_iso_week(sp.get("name", "")) == target_week:
                for p in _collect_sprint_parents(sp["id"], str(sp.get("name") or "").strip()):
                    if p.get("key") and p["key"] not in seen_keys:
                        seen_keys.add(p["key"])
                        parent_issues.append(p)
    else:
        target_sprint = ju.resolve_sprint_object(base, board_id, sprint_arg=sprint_arg, role=role)
        if not target_sprint:
            print(f"Error: Sprint '{sprint_arg or 'active sprint'}' not found on board {board_id}.", file=sys.stderr)
            sys.exit(1)
        s_id, s_name = target_sprint["id"], target_sprint["name"].strip()
        sprint_head = ju._check_git_repo_head_state(repo_root, sprint_name=s_name)
        if sprint_head["behind_count"] > 0:
            if not allow_detached:
                raise ValueError(
                    f"Error: Refusing qa-audit in '{repo_root}': {'; '.join(sprint_head['warnings'])} "
                    "Checkout the target sprint branch (or pass --repo-root <DIR> / --allow-detached to override)."
                )
            for w in sprint_head["warnings"]:
                print(f"Warning: {w}", file=sys.stderr)
        print(f"Conducting QA process-compliance audit for Sprint '{s_name}' (ID: {s_id})...")
        parent_issues = _collect_sprint_parents(s_id, s_name)

    for p in parent_issues:
        for st in p.get("fields", {}).get("subtasks", []):
            st_key = st.get("key")
            if st_key and not st.get("comments"):
                if st_key in subtask_comments:
                    st["comments"] = subtask_comments[st_key]
                else:
                    try:
                        st["comments"] = ju.jira_request(f"{base}/rest/api/2/issue/{st_key}/comment", role=role).get("comments", [])
                    except Exception:
                        st["comments"] = []

    import math
    import random
    completed_parents = [
        p for p in parent_issues
        if p.get("fields", {}).get("status", {}).get("name", "").lower()
        in ("final review (human)", "final review", "erledigt", "closed", "done")
    ]
    total_merged = len(completed_parents)
    seed = random.randint(10000, 99999) if seed is None else int(seed)
    if is_weekly_mode:
        min_req = max(2, int(sample_size)) if sample_size is not None else 2
        strat_res = ju.select_stratified_weekly_qa_sample(completed_parents, seed=seed, sample_rate=eff_sample_rate, min_sample=min_req)
        sampled = strat_res["selected"] if isinstance(strat_res, dict) else list(strat_res)
    else:
        effective_sample_size = 0 if total_merged == 0 else (total_merged if total_merged < 2 else min(
            max(2, math.ceil(total_merged * eff_sample_rate)) if sample_size is None else max(int(sample_size), max(2, math.ceil(total_merged * eff_sample_rate))),
            total_merged,
        ))
        sampled = random.Random(seed).sample(completed_parents, effective_sample_size) if effective_sample_size > 0 and len(completed_parents) >= effective_sample_size else list(completed_parents)

    audit_results = []
    overall_compliant = True

    req_master_path = os.path.join(repo_root, "docs", "requirements.md")
    tst_master_path = os.path.join(repo_root, "docs", "tests.md")
    req_master_text = ""
    tst_master_text = ""
    if os.path.isfile(req_master_path):
        try:
            with open(req_master_path, "r", encoding="utf-8") as f:
                req_master_text = f.read()
        except Exception as _exc:
            _log_swallowed_exception("qa_audit.qa_audit:765", _exc)
    if os.path.isfile(tst_master_path):
        try:
            with open(tst_master_path, "r", encoding="utf-8") as f:
                tst_master_text = f.read()
        except Exception as _exc:
            _log_swallowed_exception("qa_audit.qa_audit:771", _exc)

    # REQ-PRO-091.6: Load all living requirement domain shards with fallback to requirements.md
    req_shards_dir = os.path.join(repo_root, "docs", "requirements")
    shard_req_text = ""
    if os.path.isdir(req_shards_dir):
        for fname in sorted(os.listdir(req_shards_dir)):
            if fname.endswith(".md"):
                try:
                    with open(os.path.join(req_shards_dir, fname), "r", encoding="utf-8") as f:
                        shard_req_text += f.read() + "\n"
                except Exception as _exc:
                    _log_swallowed_exception("qa_audit.qa_audit:783", _exc)

    combined_req_text = (shard_req_text + "\n" + req_master_text) if shard_req_text else req_master_text
    master_req_ids = extract_concrete_req_ids(combined_req_text)

    for item in sampled:
        key = item.get("key")
        summary = item.get("fields", {}).get("summary", "")
        subtasks = item.get("fields", {}).get("subtasks", [])

        # 6. PO Approval & Provenance (REQ-PRO-105.3 / Dimension 6)
        po_approval_pass, po_reason = ju.verify_po_approval_changelog(
            item, base_url=base, role=role, config=config
        )

        # REQ-PRO-134.3: Exempt SUP.9 non-code resolutions (duplicate/rejected/cannot-reproduce)
        is_sup9_non_code, sup9_labels = _is_sup9_non_code_resolution(item)
        if is_sup9_non_code:
            ticket_compliant = po_approval_pass
            if not ticket_compliant:
                overall_compliant = False
            failed_cats = [] if po_approval_pass else ["PO Approval Provenance"]
            audit_results.append({
                "key": key,
                "summary": summary,
                "deliv_pass": True,
                "gate_pass": True,
                "role_sep_pass": True,
                "living_doc_pass": True,
                "commit_pass": True,
                "po_approval_pass": po_approval_pass,
                "po_reason": po_reason,
                "sup9_non_code": True,
                "sup9_labels": sup9_labels,
                "compliant": ticket_compliant,
                "deliv_details": {},
                "failed_categories": failed_cats,
            })
            continue

        # Fetch full parent comments first so authentic Jira escalation provenance is available
        comment_obj = item.get("fields", {}).get("comment") or {}
        parent_comments = comment_obj.get("comments", []) or []
        if comment_obj.get("total", len(parent_comments)) > len(parent_comments) and key:
            try:
                c_res = ju.jira_request(f"{base}/rest/api/2/issue/{key}/comment", role=role)
                if c_res.get("comments"):
                    parent_comments = c_res["comments"]
            except Exception as _exc:
                _log_swallowed_exception("qa_audit.qa_audit:832", _exc)

        # 1. Lifecycle Deliverables (Risk-Tier aware: Tier A = 4 docs, Tier B = 1 combined tickets/<KEY>.md, Tier C = none)
        ticket_tier = ju.get_issue_risk_tier(item)
        auto_esc_origin = (
            _resolve_auto_escalated_origin_tier(key, repo_root=repo_root, parent_comments=parent_comments)
            if ticket_tier == "tier-a"
            else None
        )
        deliv_tier = auto_esc_origin or ticket_tier
        combined_ticket_doc = os.path.isfile(os.path.join(repo_root, "docs", "engineering", "tickets", f"{key}.md"))
        if deliv_tier == "tier-c":
            deliv_checks = {"tier_c_fast_lane": True}
            deliv_pass = True
        elif deliv_tier == "tier-b" and combined_ticket_doc:
            deliv_checks = {"combined_ticket_doc": True}
            deliv_pass = True
        else:
            deliv_checks = {
                "analysis": os.path.isfile(os.path.join(repo_root, "docs", "engineering", "analysis", f"{key}_analysis.md")),
                "test_spec": (
                    os.path.isfile(os.path.join(repo_root, "docs", "engineering", "test_specs", f"{key}_test_spec.md"))
                    or os.path.isfile(os.path.join(repo_root, "docs", "engineering", "specifications", f"{key}_spec.md"))
                ),
                "plan": (
                    os.path.isfile(os.path.join(repo_root, "docs", "engineering", "plans", f"{key}_plan.md"))
                    or os.path.isfile(os.path.join(repo_root, "docs", "engineering", "plans", f"{key}_impl_plan.md"))
                ),
                "walkthrough": os.path.isfile(os.path.join(repo_root, "docs", "engineering", "walkthroughs", f"{key}_walkthrough.md")),
            }
            deliv_pass = all(deliv_checks.values()) or (deliv_tier != "tier-a" and combined_ticket_doc)

        # 2. Stage Subtask Lifecycle Progression
        gate_pass = _evaluate_qa_gate_progression(
            ticket_tier, key, subtasks, parent_comments, repo_root=repo_root
        )

        # 3. 4-Augen-Prinzip & Role Separation (REQ-PRO-091.6)
        role_sep_pass = _evaluate_qa_role_separation(subtasks, parent_comments)

        # 4. Living Documentation Parity (REQ-PRO-091.6 / REQ-PRO-118.4 / ATT-9888)
        desc_text = extract_text_from_description(item.get("fields", {}).get("description"))
        ticket_text_combined = f"{summary} {desc_text}"
        referenced_reqs = extract_concrete_req_ids(ticket_text_combined)

        for d_path in [
            os.path.join(repo_root, "docs", "engineering", "test_specs", f"{key}_test_spec.md"),
            os.path.join(repo_root, "docs", "engineering", "analysis", f"{key}_analysis.md"),
            os.path.join(repo_root, "docs", "engineering", "walkthroughs", f"{key}_walkthrough.md"),
            os.path.join(repo_root, "docs", "engineering", "tickets", f"{key}.md"),
        ]:
            if os.path.isfile(d_path):
                try:
                    with open(d_path, "r", encoding="utf-8") as f:
                        referenced_reqs.update(extract_concrete_req_ids(f.read()))
                except Exception as _exc:
                    _log_swallowed_exception("qa_audit.qa_audit:888", _exc)

        for line in combined_req_text.splitlines():
            if key in line:
                referenced_reqs.update(extract_concrete_req_ids(line))

        if referenced_reqs and master_req_ids:
            living_doc_pass = referenced_reqs.issubset(master_req_ids)
        elif key in combined_req_text or key in req_master_text:
            living_doc_pass = True
        elif deliv_tier == "tier-c" and not referenced_reqs:
            # ATT-9542 / ATT-10509 / Rule 4.1: tier-c (incl. auto-escalated) without behavior/REQ changes omit living REQ edits
            living_doc_pass = True
        else:
            living_doc_pass = False

        # 5. Commit Hygiene (REQ-PRO-118.4)
        commit_pass = False
        key_pat = re.compile(
            rf"(?:^{re.escape(key)}:|\[{re.escape(key)}\]|^[a-zA-Z0-9_-]+\({re.escape(key)}\):|\({re.escape(key)}\)|^Ticket:\s*{re.escape(key)}\b)",
            re.MULTILINE,
        )
        try:
            cmd_all = ["git", "log", f"--grep={key}", "-n", "20", "--format=%s%n%b%x1e"]
            res_all = subprocess.run(cmd_all, cwd=repo_root, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, timeout=5)
            if res_all.returncode == 0 and res_all.stdout.strip():
                for entry in res_all.stdout.split("\x1e"):
                    entry_s = entry.strip()
                    if entry_s and key_pat.search(entry_s):
                        commit_pass = True
                        break
        except Exception:
            commit_pass = False

        ticket_compliant = deliv_pass and gate_pass and role_sep_pass and living_doc_pass and commit_pass and po_approval_pass
        if not ticket_compliant:
            overall_compliant = False

        failed_cats = []
        if not deliv_pass:
            failed_cats.append("Lifecycle Deliverables")
        if not gate_pass:
            failed_cats.append("Stage Subtask Progression")
        if not role_sep_pass:
            failed_cats.append("4-Augen Role Separation")
        if not living_doc_pass:
            failed_cats.append("Living Documentation Parity")
        if not commit_pass:
            failed_cats.append("Commit Hygiene")
        if not po_approval_pass:
            failed_cats.append("PO Approval Provenance")

        audit_results.append({
            "key": key,
            "summary": summary,
            "tier": ticket_tier,
            "auto_escalated_origin": auto_esc_origin,
            "deliv_pass": deliv_pass,
            "gate_pass": gate_pass,
            "role_sep_pass": role_sep_pass,
            "living_doc_pass": living_doc_pass,
            "commit_pass": commit_pass,
            "po_approval_pass": po_approval_pass,
            "po_reason": po_reason,
            "sup9_non_code": False,
            "sup9_labels": [],
            "compliant": ticket_compliant,
            "deliv_details": deliv_checks,
            "failed_categories": failed_cats,
        })

    # REQ-PRO-091.3 / ATT-8153: Deduplicated Corrective Action Ticket Creation
    if not overall_compliant:
        category_to_tickets = {}
        for r in audit_results:
            if not r["compliant"]:
                for cat in r.get("failed_categories", []):
                    category_to_tickets.setdefault(cat, []).append(r["key"])

        category_to_ca_key = {}
        for cat, ticket_keys in category_to_tickets.items():
            summary_title = f"[QA Corrective Action] {cat} - Sprint {s_name}"
            existing_key = None
            jql = f'project = ATT AND summary ~ "\\"{summary_title}\\""'
            s_issues = ju.paged_jql_search(jql, ["summary"], role=role, config=config, max_total=5)
            for issue in s_issues:
                if summary_title.lower() in issue.get("fields", {}).get("summary", "").lower():
                    existing_key = issue.get("key")
                    break

            if not existing_key and board_id:
                b_url = f"{base}/rest/agile/1.0/board/{board_id}/backlog?maxResults=50&fields=summary"
                b_res = ju.jira_request(b_url, role=role)
                for issue in b_res.get("issues", []):
                    if summary_title.lower() in issue.get("fields", {}).get("summary", "").lower():
                        existing_key = issue.get("key")
                        break

            if existing_key:
                category_to_ca_key[cat] = existing_key
            else:
                desc = (
                    f"## QA Process Non-Conformance: {cat}\n\n"
                    f"* **Sprint**: {s_name} (ID: {s_id})\n"
                    f"* **Audited Tickets**: {', '.join(ticket_keys)}\n"
                    f"* **Auditor**: `{role}`\n\n"
                    f"### Remediation Action Required\n"
                    f"Investigate root cause of process non-conformance under ASPICE SUP.1 (Quality Assurance) "
                    f"and enact systemic countermeasures prior to next sprint planning."
                )
                new_ca_key = ju.create_issue(
                    summary=summary_title,
                    description=desc,
                    issuetype_id="10008",  # Verbesserung
                    parent_key="ATT-8138",
                    role=role,
                    add_to_sprint=False,
                    rank_top=True,
                )
                if not new_ca_key or str(new_ca_key).startswith("ATT-CA-"):
                    raise RuntimeError(
                        f"Invalid QA Corrective Action key '{new_ca_key}' returned for '{cat}' (REQ-PRO-118.2)."
                    )
                category_to_ca_key[cat] = new_ca_key

        for r in audit_results:
            if not r["compliant"]:
                ca_keys = [category_to_ca_key[c] for c in r.get("failed_categories", []) if c in category_to_ca_key]
                if ca_keys:
                    r["ca_keys"] = ca_keys
                    browse_base = ju.get_jira_browse_base_url(config)
                    r["corrective_action"] = ", ".join(f"[{k}]({browse_base}/browse/{k})" for k in ca_keys)

    md_content = format_qa_audit_markdown(
        sprint_info={"id": s_id, "name": s_name},
        audit_results=audit_results,
        overall_compliant=overall_compliant,
        auditor_role=role,
        total_tickets=total_merged,
        random_seed=seed,
        provenance=provenance,
        sample_rate=eff_sample_rate,
        is_weekly=is_weekly_mode,
    )

    if not out_path:
        if is_weekly_mode:
            wk_slug = re.sub(r"[-/\s]+", "_", s_name)
            out_path = os.path.join(repo_root, "docs", "engineering", "qa_audits", f"weekly_audit_{wk_slug}.md")
        else:
            slug = re.sub(r"[/\\ ]+", "_", s_name).lower()
            if not slug.startswith("sprint_"):
                slug = f"sprint_{slug}"
            if not slug.endswith(".md"):
                slug += ".md"
            out_path = os.path.join(repo_root, "docs", "engineering", "qa_audits", slug)

    out_dir = os.path.dirname(out_path)
    if out_dir:
        os.makedirs(out_dir, exist_ok=True)

    with open(out_path, "w", encoding="utf-8") as f:
        f.write(md_content)

    print(f"Sprint QA process-compliance audit exported to {out_path} ({len(audit_results)} sampled tickets audited).")
    return out_path, audit_results


def format_review_markdown(
    sprint_info,
    reviewer,
    review_type,
    vendor,
    model,
    version,
    scope,
    verdict,
    findings,
    tickets,
    date_str,
):
    s_name = sprint_info.get("name", "Active Sprint")
    s_id = sprint_info.get("id", "N/A")
    t_str = ", ".join(tickets) if isinstance(tickets, (list, set, tuple)) else str(tickets)

    findings_clean = findings.strip() if findings else ""
    if verdict in ("SKIPPED", "NOT PERFORMED"):
        if not findings_clean.startswith("### [PROCESS DEVIATION") and not findings_clean.startswith("[PROCESS DEVIATION"):
            findings_text = f"### [PROCESS DEVIATION — Rule 1.3]\n{findings_clean}"
        else:
            findings_text = findings_clean
    else:
        findings_text = findings_clean

    lines = [
        f"# Independent QA Review Record: Sprint {s_name}",
        "",
        f"* **Reviewer**: {reviewer}",
        f"* **Review Type**: {review_type}",
        f"* **Date**: {date_str}",
        f"* **Sprint**: {s_name} (ID: {s_id})",
        f"* **Reviewed Ticket(s) / Commit(s)**: {t_str}",
        f"* **Scope**: {scope}",
        f"* **Verdict**: **{verdict}**",
        "",
        "---",
        "",
        "## 1. Review Summary & Traceable Metadata",
        f"* **Reviewer Name / Vendor**: {reviewer}",
        f"* **Vendor**: {vendor}",
        f"* **Model & Version**: {model} (v{version})",
        f"* **Authoring Agent Vendor**: Google DeepMind (Gemini Flash / Pro)",
        f"* **Review Date**: {date_str}",
        f"* **Reviewed Target(s)**: {t_str}",
        f"* **Scope**: {scope}",
        "",
        "---",
        "",
        "## 2. Findings & Assessment Notes",
        findings_text,
        "",
        "---",
        "",
        "## 3. Decision & Sign-off",
        f"* **Verdict**: **{verdict}**",
        "* **Evidence Status**: Committed to repository under `docs/engineering/reviews/` per REQ-PRO-062.",
        "",
    ]
    return "\n".join(lines)


ALLOWED_REVIEW_VERDICTS = {"PASS", "FAIL", "SKIPPED", "NOT PERFORMED", "PARTIAL"}
_HUMAN_REVIEW_TOKENS = frozenset({"human", "user", "human process owner"})
_AI_PLACEHOLDER_TOKENS = frozenset(
    {"human", "user", "human process owner", "external ai model", "n/a", "none", "unknown"}
)


def _classify_review_actor(review_type=None, vendor=None, model=None, version=None, scope=None):
    """Resolve Human (Layer 4) vs Cross-Vendor AI (Layer 5) review metadata without name-guessing."""
    if review_type is not None:
        rt_clean = str(review_type).strip().lower()
        if rt_clean not in ("human", "cross-vendor-ai"):
            raise ValueError(
                f"Invalid review_type '{review_type}'. Allowed values: human, cross-vendor-ai."
            )
    else:
        rt_clean = None

    vendor_clean = str(vendor).strip() if vendor is not None and str(vendor).strip() else None
    model_clean = str(model).strip() if model is not None and str(model).strip() else None
    version_clean = str(version).strip() if version is not None and str(version).strip() else None
    scope_clean = str(scope).strip() if scope is not None and str(scope).strip() else None

    vendor_is_human = bool(vendor_clean and vendor_clean.lower() in _HUMAN_REVIEW_TOKENS)
    model_is_human = bool(model_clean and model_clean.lower() in _HUMAN_REVIEW_TOKENS)
    has_non_human_vendor = bool(vendor_clean and not vendor_is_human)
    has_non_human_model = bool(model_clean and not model_is_human)

    if rt_clean == "human":
        if has_non_human_vendor or has_non_human_model:
            raise ValueError(
                "Conflicting flags: --review-type=human cannot be combined with non-human AI --vendor or --model."
            )
        effective_type = "human"
    elif rt_clean == "cross-vendor-ai":
        effective_type = "cross-vendor-ai"
    elif has_non_human_vendor or has_non_human_model:
        effective_type = "cross-vendor-ai"
    else:
        effective_type = "human"

    if effective_type == "human":
        return (
            "Human",
            "Human Process Owner",
            version_clean or "N/A",
            "Human Sprint Review (Layer 4)",
            scope_clean or "Ceremony 2 Sprint Review",
        )

    if not vendor_clean or vendor_clean.lower() in _AI_PLACEHOLDER_TOKENS:
        raise ValueError(
            "Cross-Vendor AI review requires an explicit non-human --vendor (e.g. 'Anthropic', 'OpenAI')."
        )
    if not model_clean or model_clean.lower() in _AI_PLACEHOLDER_TOKENS:
        raise ValueError(
            "Cross-Vendor AI review requires an explicit --model (e.g. 'claude-3-7-sonnet', 'gpt-4o')."
        )
    return (
        vendor_clean,
        model_clean,
        version_clean or "N/A",
        "Cross-Vendor AI Review (Layer 5)",
        scope_clean or "Layer 5 Cross-Vendor Review",
    )


def record_review(
    sprint_arg=None,
    ticket_key=None,
    reviewer=None,
    vendor=None,
    model=None,
    version=None,
    scope=None,
    verdict=None,
    findings=None,
    out_path=None,
    role="coordinator",
    as_role=None,
    repo_root=None,
    review_type=None,
):
    """
    REQ-PRO-062.1 / REQ-PRO-062.2:
    Records an independent review (Human Ceremony 2 Sprint Review or Cross-Vendor AI Review)
    into docs/engineering/reviews/<sprint_or_review>.md.
    """
    if as_role:
        role = as_role
    if repo_root is None:
        repo_root = os.getcwd()

    if not verdict:
        raise ValueError(
            "Review verdict is required. Allowed verdicts: "
            + ", ".join(sorted(ALLOWED_REVIEW_VERDICTS))
        )
    verdict_clean = verdict.upper().strip()
    if verdict_clean not in ALLOWED_REVIEW_VERDICTS:
        raise ValueError(
            f"Invalid verdict '{verdict}'. Allowed verdicts: "
            + ", ".join(sorted(ALLOWED_REVIEW_VERDICTS))
        )

    if not findings or not str(findings).strip():
        if verdict_clean in ("PASS", "FAIL"):
            raise ValueError(
                f"Review findings are mandatory for verdict '{verdict_clean}'. "
                "Provide --findings with assessment details."
            )
        elif verdict_clean in ("SKIPPED", "NOT PERFORMED"):
            raise ValueError(
                f"A skip rationale is mandatory for verdict '{verdict_clean}'. "
                "Provide --findings with justification."
            )
        else:
            raise ValueError(
                f"Findings are mandatory for verdict '{verdict_clean}'. "
                "Provide --findings with assessment details."
            )

    raw_vendor = str(vendor).strip() if vendor is not None and str(vendor).strip() else None
    raw_reviewer = str(reviewer).strip() if reviewer is not None and str(reviewer).strip() else ""
    vendor, model, version, review_type, scope = _classify_review_actor(
        review_type=review_type,
        vendor=vendor,
        model=model,
        version=version,
        scope=scope,
    )

    effective_role = (role or "coordinator").strip().lower()
    is_human_actor = effective_role in ("human", "user", "rainer")
    if review_type == "Human Sprint Review (Layer 4)" and not is_human_actor:
        if verdict_clean not in ("NOT PERFORMED", "SKIPPED"):
            raise ValueError(
                f"Actor guardrail violation (ATT-9496 / Finding K2-R): Autonomous role '{effective_role}' "
                f"cannot record Layer 4 Human Sprint Review with verdict '{verdict_clean}'. "
                "Autonomous deferrals MUST use --verdict 'NOT PERFORMED' or 'SKIPPED' (only human actors may record PASS/PARTIAL/FAIL)."
            )
        if raw_vendor and raw_vendor.lower() in _HUMAN_REVIEW_TOKENS:
            raise ValueError(
                f"Actor guardrail violation (ATT-9496 / Finding K2-R): Autonomous role '{effective_role}' "
                f"cannot attribute Vendor: '{raw_vendor}' on a Layer 4 Human Sprint Review. "
                "Omit --vendor so truthful autonomous agent deferral metadata is recorded."
            )
        vendor = f"Autonomous Agent ({effective_role})"
        model = f"Autonomous {effective_role} (Layer 4 Human Review Deferred)"
        if not raw_reviewer or raw_reviewer.lower() in _HUMAN_REVIEW_TOKENS:
            reviewer = f"Autonomous {effective_role} (Deferred Layer 4)"
        else:
            reviewer = f"{raw_reviewer} (Recorded by autonomous {effective_role}; Human Review Deferred)"
    else:
        reviewer = raw_reviewer or "Human"

    config = ju.get_config(role=role)
    base = ju.get_jira_browse_base_url(config)

    s_name = sprint_arg or "Active Sprint"
    s_id = "N/A"
    try:
        boards = ju.jira_request(f"{base}/rest/agile/1.0/board", role=role).get("values", [])
        if boards:
            board_id = boards[0]["id"]
            target_sprint = ju.resolve_sprint_object(base, board_id, sprint_arg=sprint_arg, role=role)
            if target_sprint:
                s_id = target_sprint["id"]
                s_name = target_sprint["name"].strip()
    except Exception as _exc:
        _log_swallowed_exception("qa_audit.record_review:1289", _exc)

    verdict_clean = verdict.upper().strip() if verdict else "PASS"
    date_str = ju.datetime.now().strftime("%Y-%m-%d %H:%M:%S")

    tickets = []
    if ticket_key:
        if isinstance(ticket_key, str) and "," in ticket_key:
            tickets = [t.strip() for t in ticket_key.split(",") if t.strip()]
        else:
            tickets = [str(ticket_key).strip()]
    else:
        try:
            if s_id != "N/A":
                issues = ju.fetch_all_sprint_issues(base, s_id, "summary,issuetype,labels", role=role)
                tickets = [
                    i["key"] for i in issues
                    if not i.get("fields", {}).get("issuetype", {}).get("subtask", False)
                    and not ju.is_ceremony_retro_ticket(i)
                    and i.get("key") != "ATT-232"
                ]
        except Exception as _exc:
            _log_swallowed_exception("qa_audit.record_review:1311", _exc)
        if not tickets:
            tickets = [f"Sprint {s_name} tickets"]

    md_content = format_review_markdown(
        sprint_info={"id": s_id, "name": s_name},
        reviewer=reviewer,
        review_type=review_type,
        vendor=vendor,
        model=model,
        version=version,
        scope=scope,
        verdict=verdict_clean,
        findings=findings,
        tickets=tickets,
        date_str=date_str,
    )

    if not out_path:
        slug = re.sub(r"[/\\ ]+", "_", s_name).lower()
        if not slug.startswith("sprint_"):
            slug = f"sprint_{slug}"
        if not slug.endswith(".md"):
            slug += ".md"
        out_path = os.path.join(repo_root, "docs", "engineering", "reviews", slug)

    out_dir = os.path.dirname(out_path)
    if out_dir:
        os.makedirs(out_dir, exist_ok=True)

    with open(out_path, "w", encoding="utf-8") as f:
        f.write(md_content)

    print(f"Independent QA review record exported to {out_path}.")
    return out_path, {
        "reviewer": reviewer,
        "review_type": review_type,
        "vendor": vendor,
        "model": model,
        "version": version,
        "scope": scope,
        "verdict": verdict_clean,
        "tickets": tickets,
        "date": date_str,
    }


def parse_qa_audit_cli_args(remaining_argv):
    """Parse CLI arguments for the `qa-audit` subcommand."""
    sprint_arg = None
    sample_arg = None
    out_arg = None
    seed_arg = None
    repo_root_arg = None
    allow_detached_arg = False
    model_arg = None
    vendor_arg = None
    author_vendor_arg = "google"
    weekly_arg = None
    idx = 1
    while idx < len(remaining_argv):
        a = remaining_argv[idx]
        if a.startswith("--sprint="):
            sprint_arg = a.split("=", 1)[1]
        elif a == "--sprint" and idx + 1 < len(remaining_argv):
            sprint_arg = remaining_argv[idx + 1]
            idx += 1
        elif a.startswith("--weekly="):
            weekly_arg = a.split("=", 1)[1]
        elif a == "--weekly" and idx + 1 < len(remaining_argv):
            weekly_arg = remaining_argv[idx + 1]
            idx += 1
        elif a.startswith("--sample="):
            sample_arg = int(a.split("=", 1)[1])
        elif a == "--sample" and idx + 1 < len(remaining_argv):
            sample_arg = int(remaining_argv[idx + 1])
            idx += 1
        elif a.startswith("--seed="):
            seed_arg = int(a.split("=", 1)[1])
        elif a == "--seed" and idx + 1 < len(remaining_argv):
            seed_arg = int(remaining_argv[idx + 1])
            idx += 1
        elif a.startswith("--out="):
            out_arg = a.split("=", 1)[1]
        elif a == "--out" and idx + 1 < len(remaining_argv):
            out_arg = remaining_argv[idx + 1]
            idx += 1
        elif a.startswith("--repo-root="):
            repo_root_arg = a.split("=", 1)[1]
        elif a == "--repo-root" and idx + 1 < len(remaining_argv):
            repo_root_arg = remaining_argv[idx + 1]
            idx += 1
        elif a == "--allow-detached":
            allow_detached_arg = True
        elif a.startswith("--model="):
            model_arg = a.split("=", 1)[1]
        elif a == "--model" and idx + 1 < len(remaining_argv):
            model_arg = remaining_argv[idx + 1]
            idx += 1
        elif a.startswith("--vendor="):
            vendor_arg = a.split("=", 1)[1]
        elif a == "--vendor" and idx + 1 < len(remaining_argv):
            vendor_arg = remaining_argv[idx + 1]
            idx += 1
        elif a.startswith("--author-vendor="):
            author_vendor_arg = a.split("=", 1)[1]
        elif a == "--author-vendor" and idx + 1 < len(remaining_argv):
            author_vendor_arg = remaining_argv[idx + 1]
            idx += 1
        elif not a.startswith("--") and not sprint_arg:
            sprint_arg = a
        idx += 1
    return {
        "sprint_arg": sprint_arg,
        "sample_size": sample_arg,
        "out_path": out_arg,
        "seed": seed_arg,
        "repo_root": repo_root_arg,
        "allow_detached": allow_detached_arg,
        "model": model_arg,
        "vendor": vendor_arg,
        "author_vendor": author_vendor_arg,
        "weekly": weekly_arg,
    }

