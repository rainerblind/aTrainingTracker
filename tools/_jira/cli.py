"""Modularized Jira subsystem `cli` behind `tools/jira_util.py`."""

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
from _jira.diagnostics import _facade_file, _log_swallowed_exception, active_facade, ju

USAGE_TEXT = (
    "Usage: jira_util.py [--as agent1|agent2|coordinator|qa] <command> [args]\n"
    "Commands:\n"
    "  list                                                  List active sprint issues\n"
    "  list-epics                                            List all project Epics with Done/Open child ticket counts\n"
    "  close-epic KEY                                        Close an Epic after triple guardrail verification (coordinator only)\n"
    "  show KEY                                              Show issue details, description, comments, and subtasks\n"
    "  set-points KEY POINTS                                 Set Fibonacci story points (customfield_10016): 0, 1, 2, 3, 5, 8, 13, 21, or 'none'\n"
    "  set-tier KEY <tier-a|tier-b|tier-c> [--po-override] [--reason TEXT]\n"
    "                                                        Set or escalate risk tier in customfield_10206 + labels (ATT-9540, ATT-9963; silent downgrade blocked)\n"
    "  backfill-tier-field [--dry-run]                       Sync customfield_10206 from legacy tier-* labels on open 447/453/454/active sprint tickets\n"
    "  status KEY                                            Show issue status\n"
    "  search JQL                                            Search issues using JQL\n"
    "  ensure-retro                                          Check/create 'Review & Retro' ticket in the active sprint (and normalize bare titles)\n"
    "  close-retro KEY [--sprint <ID|NAME>] [--retro-file <FILE>]\n"
    "                                                        Close a per-Schicht Review & Retro ticket to Erledigt after verifying rollup evidence (coordinator only)\n"
    "  ensure-weekly-retro                                   Check/create rolling 'Wochen Review & Retro' ticket under ATT-232\n"
    "  post-weekly-rollup [--sprint <ID|NAME>] [--retro-file <FILE>] [--note <TEXT>] [--weekly-key <KEY>] [--no-scorecard]\n"
    "  post-schicht-handoff --schicht <NAME> [--sha <SHA>] [--tier2-mode <MODE>] [--tier2-status <STATUS>] [--delivered <CSV>] [--sp <N>] [--wip <CSV>] [--apk <STATUS>] [--archived-453 <N>] [--blockers <CSV>] [--week <YYYY-KWww>] [--sprint-id <ID>] [--metrics-cache <PATH>]\n"
    "                                                        Idempotently post Schicht Retro insights, proposals & QA findings to rolling Wochen Review & Retro\n"
    "  ensure-weekly-reviews [--force] [--claude-completion]\n"
    "                                                        Check/create mandatory 8-pillar Weekly Review, ASPICE Audit, Emulator Sweep, Full Test Suite, QA Sample, Play Store Beta, Reddit Community Scan & PO Decision Session tickets\n"
    "  draw-weekly-qa-sample [--week YYYY-KWww] [--ticket KEY] [--seed N] [--out-meta FILE | --no-meta] [--persist] [--json]\n"
    "                                                        Draw/finalize stratified >=5% weekly QA sample using resolved + Final Review (Human), excluding ceremony tickets and persisting full candidate pool\n"
    "  ensure-claude-completion-reviews [--domain SLICE] [--limit N] [--dry-run] [--rank-top]\n"
    "                                                        Schedule Claude-completion code-review tickets for AUDITED_GEMINI_ONLY / PENDING* slices at their recorded SHA (ATT-10516)\n"
    "  post-hoc-rereview-next [--limit N] [--priority P0|P1|P2] [--json]\n"
    "                                                        List PENDING rows in post_hoc_claude_rereview_queue.md in strict P0-first drainage order (ATT-10516)\n"
    "  post-hoc-rereview-complete KEY --conv-id ID --plan-model MODEL [--defects N] [--followups K1,K2]\n"
    "                                                        Mark a post_hoc_claude_rereview_queue.md row COMPLETED with Claude conv_id, planModel & defect count (ATT-10516)\n"
    "  add-label KEY LABEL[,LABEL2]                          Append label(s) to an issue idempotently\n"
    "  link-issue FROM_KEY TO_KEY [LINK_TYPE]                Create Jira issueLink where FROM_KEY <outward> TO_KEY (e.g. Follow-up, Beifang, Relates, Blocks)\n"
    "  pack-sprint TARGET_SPRINT_ID [--lanes N] [--max-sp-per-lane SP] [--max-process-lanes K] [--process-epics K1,K2]\n"
    "                                                        JIT pull 1 highest-ranked disjoint-Epic ticket per free lane from Vom PO Freigegeben (447) respecting active sprint Epics (optional --max-sp-per-lane for legacy batch cap)\n"
    "  return-unstarted [SPRINT_ARG]                         Return untouched Zu erledigen sprint tickets to Vom PO Freigegeben (447)\n"
    "  swap-po-queue FUTURE_SPRINT_ID                        Keep Vom PO Freigegeben (447) positioned right above Product Backlog\n"
    "  carryover-wip FROM_SPRINT TO_SPRINT                   Move in-flight WIP directly across Schicht boundaries\n"
    "  archive-po-acceptance [SPRINT_ARG]                    Move completed Final Review (Human) tickets into Bereit für PO Abnahme (453)\n"
    "  route-po-action KEY                                   Label human-execution, assign human, and move PO-action ticket to Bereit für PO Abnahme (453)\n"
    "  defer-systemtest KEY                                  Label human-execution, assign human, and move outdoor/hardware field test to Bereit für PO Systemtest (454)\n"
    "  check-gate KEY                                        Verify Impl-Plan subtask is Erledigt (Gate 3)\n"
    "  submit-stage PARENT_KEY STAGE TEXT_OR_@FILE [--summary \"...\"]\n"
    "                                                        Create/update stage subtask (1..5) and move to In Überprüfung\n"
    "  submit-tier-c PARENT_KEY TEXT_OR_@FILE                Tier C Fast Lane: submit tests/screenshots directly to Final Review (Agent) (ATT-9542)\n"
    "  gate-verdict SUBTASK_KEY PASS|REVISION TEXT_OR_@FILE [--file-escape-bug] [--severity=major]\n"
    "                                                        Record agent2 gate verdict, close/advance on PASS or reopen on REVISION\n"
    "  resolve-bug KEY <rejected|duplicate|cannot-reproduce|fixed> [--duplicate-of=KEY] [--reason=TEXT]\n"
    "                                                        Record SUP.9 bug resolution label/field and audit comment (Human Gate preserved)\n"
    "  file-process-escape SUMMARY DESC [--severity=major] [--source=tier2|gate-revision] [--ticket=KEY] [--parent=ATT-232]\n"
    "                                                        Create or deduplicate a process-escape Bug (10006) via Cloud v3 JQL\n"
    "  final-review-verdict PARENT_KEY PASS|BOUNCE TEXT_OR_@FILE [--bounce-target=implementation|analysis|zu erledigen] [--vendor=anthropic|google] [--model=ID] [--allow-same-vendor-fallback] [--fallback-reason=claude_quota_exhausted|anthropic_upstream_outage] [--quota-probe=TEXT_OR_@FILE] [--probe-conv-id=ID] [--sonnet-probe-conv-id=ID] [--opus-probe-conv-id=ID] [--probe-ts=ISO_UTC] [--circuit-breaker] [--reviewer-conv-id=ID] [--plan-model=ID]\n"
    "                                                        Record Stage 6 Cold review verdict & provenance on parent ticket\n"
    "  move KEY <target>                                     Transition issue (todo|in_progress|in_review|freigabe|analysis|test|final review (agent)|final review (human))\n"
    "  comment KEY TEXT_OR_@FILE                             Add role-attributed comment\n"
    "  update-desc KEY TEXT_OR_@FILE                         Update issue description\n"
    "  update-summary KEY SUMMARY                            Update issue summary\n"
    "  set-parent KEY PARENT_EPIC_KEY                        Link issue to parent/epic\n"
    "  assign KEY ROLE_OR_ACCOUNT_ID                         Assign issue (agent1|agent2|coordinator|human)\n"
    "  upload|attach KEY FILE_PATH                           Upload attachment to issue\n"
    "  download URL FILENAME                                 Download single attachment URL\n"
    "  download-all KEY                                      Download all attachments for issue\n"
    "  versions                                              List project versions\n"
    "  set-fixversion KEY VERSION --comment \"TEXT\" [--no-comment]\n"
    "                                                        Set Lösungsversion on parent issue AND record PO review comment atomically (Rule 3.1)\n"
    "  clear-fixversion KEY                                  Clear Lösungsversion on issue\n"
    "  rank-top KEY                                          Rank issue at the very top of the backlog\n"
    "  create-subtask PARENT_KEY SUMMARY DESC [--add-to-sprint]\n"
    "  sprint-metrics [--sprint <ID|NAME>] [--record] [--post-to-retro] [--no-weekly-rollup] [--backfill=N] [--backfill-week <YYYY-KWww>] [--force] [--repo-root <DIR>] [--allow-detached]\n"
    "                                                        Calculate PA 4.1 sprint metrics and PA 4.2 SPC control limits (auto-rolls up to Wochen Review & Retro with --post-to-retro)\n"
    "  export-gates [--sprint <ID|NAME>] [--out <FILE>]\n"
    "                                                        Export sprint gate records to docs/engineering/gates/<sprint>.md\n"
    "  export-test-evidence [--sprint <ID|NAME>] [--release <TAG>] [--target <NAME>] [--out-dir <DIR>] [--test-results-dir <DIR>] [--repo-root <DIR>] [--snapshot-to <DIR>] [--archive-batch] [--merge-results-dir <DIR>] [--fresh-batches] [--min-tests <N>] [--allow-failure] [--no-kover] [--lint-status <S>] [--lint-errors <N>] [--lint-seconds <SEC>] [--lint-xml <FILE>] [--lint-baseline <FILE>] [--force]\n"
    "                                                        Export versioned test and coverage evidence to docs/engineering/test_evidence/ (preserving multi-batch JUnit XMLs)\n"
    "  qa-audit [--sprint <ID|NAME> | --weekly <YYYY-KWww>] [--sample N] [--out <FILE>] [--repo-root <DIR>] [--allow-detached] [--model <ID>] [--vendor <anthropic|google|human>] [--author-vendor <VENDOR>]\n"
    "                                                        Sample >= 2 sprint tickets and audit ASPICE process compliance (requires --as qa)\n"
    "  reserve-id DOMAIN TYPE TICKET [--count N] [--id SPECIFIC_ID] [--ttl-days D] [--ledger-dir DIR]\n"
    "                                                        Atomically reserve REQ/TST ID(s) across parallel sprint lanes\n"
    "  release-id TICKET [ID] [--ledger-dir DIR]\n"
    "                                                        Release active ID reservation(s) for a ticket\n"
    "  list-reservations [--domain DOMAIN] [--ticket TICKET] [--ledger-dir DIR] [--json]\n"
    "                                                        List active ID reservations from the shared ledger\n"
    "  record-review [--sprint <ID|NAME>] [--ticket KEY] [--reviewer NAME] [--review-type human|cross-vendor-ai] [--vendor VENDOR] [--model MODEL] [--version VER] [--scope SCOPE] [--verdict PASS|FAIL|NOT PERFORMED|SKIPPED|PARTIAL] [--findings FINDINGS] [--out FILE]\n"
    "                                                        Record Human Sprint Review or Cross-Vendor AI Review in docs/engineering/reviews/\n"
    "  check-release-acceptance [--from-ref TAG] [--to-ref REF] [--offline] [--json]\n"
    "                                                        Block release creation/tagging if any product ticket in git range is not Erledigt (ATT-9516)\n"
    "  revert-verified-reqs KEY [--bug BUG_KEY] [--reason TEXT] [--post-jira]\n"
    "                                                        Revert [Verified] REQ/TST entries linked to KEY back to [Implemented] (ATT-9516)\n"
    "  create-issue SUMMARY DESC [TYPE_ID|Bug|Feature|Verbesserung] [PARENT_KEY] [--type=...] [--parent=...] [--follow-up-of=KEY | --beifang-of=KEY] [--acceptance-window-days=N] [--bottom] [--points=N] [--severity=critical|major|minor|cosmetic]"
)

def _parse_pack_sprint_cli_args(args):
    """Parses CLI options for `pack-sprint TARGET_SPRINT_ID ...` into kwargs dict."""
    max_lanes = 3
    max_sp_per_lane = None
    max_process_lanes = ju.DEFAULT_MAX_PROCESS_LANES
    process_epics_arg = None
    idx = 0
    while idx < len(args):
        a = args[idx]
        if a.startswith("--lanes="):
            max_lanes = int(a.split("=", 1)[1])
        elif a == "--lanes" and idx + 1 < len(args):
            max_lanes = int(args[idx + 1])
            idx += 1
        elif a.startswith("--max-sp-per-lane="):
            max_sp_per_lane = float(a.split("=", 1)[1])
        elif a == "--max-sp-per-lane" and idx + 1 < len(args):
            max_sp_per_lane = float(args[idx + 1])
            idx += 1
        elif a.startswith("--max-process-lanes="):
            max_process_lanes = int(a.split("=", 1)[1])
        elif a == "--max-process-lanes" and idx + 1 < len(args):
            max_process_lanes = int(args[idx + 1])
            idx += 1
        elif a.startswith("--process-epics="):
            process_epics_arg = [x.strip() for x in a.split("=", 1)[1].split(",") if x.strip()]
        elif a == "--process-epics" and idx + 1 < len(args):
            process_epics_arg = [x.strip() for x in args[idx + 1].split(",") if x.strip()]
            idx += 1
        idx += 1
    return {
        "max_lanes": max_lanes,
        "max_sp_per_lane": max_sp_per_lane,
        "process_epics": process_epics_arg,
        "max_process_lanes": max_process_lanes,
    }


def _parse_cli_opts(args, val_flags=(), bool_flags=()):
    """Parse repeated --flag=val / --flag val options, boolean flags, and positional args."""
    opts = {f: None for f in val_flags}
    opts.update({f: False for f in bool_flags})
    pos, i = [], 0
    while i < len(args):
        a = args[i]
        if a in bool_flags:
            opts[a] = True
        elif a in val_flags and i + 1 < len(args):
            opts[a] = args[i + 1]
            i += 1
        elif "=" in a and a.split("=", 1)[0] in val_flags:
            k, v = a.split("=", 1)
            opts[k] = v
        elif a == "-" or not a.startswith("--"):
            pos.append(a)
        i += 1
    return opts, pos


def _run_draw_weekly_qa_sample_cli(remaining_argv, active_role="qa"):
    import argparse
    ap = argparse.ArgumentParser(prog="jira_util.py draw-weekly-qa-sample")
    ap.add_argument("--week", default=None)
    ap.add_argument("--ticket", default=None)
    ap.add_argument("--seed", type=int, default=None)
    meta_grp = ap.add_mutually_exclusive_group()
    meta_grp.add_argument("--out-meta", default=None)
    meta_grp.add_argument("--no-meta", action="store_true")
    ap.add_argument("--persist", action="store_true")
    ap.add_argument("--json", action="store_true")
    ns = ap.parse_args(remaining_argv[1:])
    try:
        wk_lbl, _, _ = ju._resolve_strict_iso_week(week=ns.week)
        meta_path = None if ns.no_meta else (ns.out_meta or os.path.join(os.path.abspath(os.path.join(ju._tools_dir, "..")), "docs", "engineering", "qa_audits", f"weekly_qa_{wk_lbl.replace('-', '_')}_pool.json"))
        res_meta = ju.draw_weekly_qa_sample(week=wk_lbl, ticket_key=ns.ticket, role=active_role, seed=ns.seed, out_meta=meta_path, persist_jira=ns.persist)
    except ValueError as err:
        print(f"Error: {err}", file=sys.stderr)
        sys.exit(1)
    if ns.json:
        print(json.dumps(res_meta, indent=2, ensure_ascii=False))
    else:
        it_counts = res_meta.get("issue_type_counts") or {}
        it_keys = [k for k in ju.WEEKLY_QA_EXPECTED_ISSUE_TYPES if k in it_counts] + [
            k for k in sorted(it_counts) if k not in ju.WEEKLY_QA_EXPECTED_ISSUE_TYPES and int(it_counts.get(k) or 0) > 0
        ]
        it_str = ", ".join(f"{k}={int(it_counts.get(k) or 0)}" for k in it_keys)
        print(
            f"Weekly QA sample {res_meta['week']}: N={res_meta['population_size']}, "
            f"issue_types=({it_str}), selected={res_meta['selected_keys']}, "
            f"ceremony_excluded={res_meta['ceremony_excluded_count']}"
        )
        missing_types = ju._find_missing_weekly_qa_issue_types(it_counts, res_meta.get("population_size", 0))
        if missing_types:
            print(
                f"Warning: Weekly QA sample {res_meta['week']} pool (N={res_meta['population_size']}) has 0 tickets for expected issue type(s): {', '.join(missing_types)}",
                file=sys.stderr,
            )




def main(argv=None, facade=None):
    """CLI entrypoint executing with explicit facade context (`test_host_memory_hygiene.py`)."""
    with active_facade(facade):
        _argv = sys.argv if argv is None else argv
        _prev_argv = sys.argv
        sys.argv = _argv
        try:
            active_role, remaining_argv = ju.parse_role_from_args(sys.argv[1:])

            if len(remaining_argv) < 1 or remaining_argv[0] in ("-h", "--help", "help"):
                print(USAGE_TEXT, file=sys.stderr)
                sys.exit(0 if remaining_argv and remaining_argv[0] in ("-h", "--help", "help") else 1)

            cmd = remaining_argv[0]
            if cmd == "list":
                ju.list_sprint_issues(role=active_role)
            elif cmd in ("list-epics", "list_epics"):
                ju.list_epics(role=active_role)
            elif cmd in ("close-epic", "close_epic"):
                if len(remaining_argv) < 2:
                    print("Usage: jira_util.py close-epic <EPIC_KEY>", file=sys.stderr)
                    sys.exit(1)
                ju.close_epic(remaining_argv[1], role=active_role)
            elif cmd in ("ensure-retro", "ensure_retro"):
                ju.ensure_retro_ticket(role=active_role)
            elif cmd in ("close-retro", "close_retro"):
                if len(remaining_argv) < 2:
                    print("Usage: jira_util.py --as coordinator close-retro <KEY> [--sprint <ID|NAME>] [--retro-file <FILE>]", file=sys.stderr)
                    sys.exit(1)
                retro_k = remaining_argv[1]
                sprint_arg = None
                retro_file_arg = None
                idx = 2
                while idx < len(remaining_argv):
                    a = remaining_argv[idx]
                    if a.startswith("--sprint="):
                        sprint_arg = a.split("=", 1)[1]
                    elif a == "--sprint" and idx + 1 < len(remaining_argv):
                        sprint_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--retro-file="):
                        retro_file_arg = a.split("=", 1)[1]
                    elif a == "--retro-file" and idx + 1 < len(remaining_argv):
                        retro_file_arg = remaining_argv[idx + 1]
                        idx += 1
                    idx += 1
                ju.close_retro_ticket(retro_k, sprint_arg=sprint_arg, retro_file=retro_file_arg, role=active_role)
            elif cmd in ("ensure-weekly-retro", "ensure_weekly_retro"):
                sprint_arg = None
                week_arg = None
                idx = 1
                while idx < len(remaining_argv):
                    a = remaining_argv[idx]
                    if a.startswith("--sprint="):
                        sprint_arg = a.split("=", 1)[1]
                    elif a == "--sprint" and idx + 1 < len(remaining_argv):
                        sprint_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--week="):
                        week_arg = a.split("=", 1)[1]
                    elif a == "--week" and idx + 1 < len(remaining_argv):
                        week_arg = remaining_argv[idx + 1]
                        idx += 1
                    idx += 1
                ju.ensure_weekly_retro_ticket(role=active_role, sprint_name=sprint_arg, target_week=week_arg)
            elif cmd in ("post-weekly-rollup", "post_weekly_rollup"):
                opts = {"sprint": None, "retro-file": None, "note": None, "weekly-key": None}
                no_scorecard, idx = False, 1
                while idx < len(remaining_argv):
                    a = remaining_argv[idx]
                    if a == "--no-scorecard":
                        no_scorecard = True
                    else:
                        matched = False
                        for k in opts:
                            if a.startswith(f"--{k}=") or (a == f"--{k}" and idx + 1 < len(remaining_argv)):
                                opts[k] = a.split("=", 1)[1] if "=" in a else remaining_argv[idx + 1]
                                idx += 0 if "=" in a else 1
                                matched = True
                                break
                        if not matched and not a.startswith("--") and not opts["sprint"]:
                            opts["sprint"] = a
                    idx += 1
                ju.post_weekly_retro_rollup(
                    sprint_arg=opts["sprint"], retro_file=opts["retro-file"], note=opts["note"],
                    role=active_role, sync_scorecard=(not no_scorecard), weekly_key=opts["weekly-key"],
                )
            elif cmd in ("post-schicht-handoff", "post_schicht_handoff"):
                opts = {"schicht": None, "sha": "", "tier2-mode": "merge-safety", "tier2-status": "PASS", "sp": None, "apk": "N/A", "archived-453": "0", "week": None, "sprint-id": None, "metrics-cache": None}
                lists = {"delivered": [], "wip": [], "blockers": []}
                idx = 1
                while idx < len(remaining_argv):
                    a = remaining_argv[idx]
                    matched = False
                    for k in list(opts) + list(lists):
                        if a.startswith(f"--{k}=") or (a == f"--{k}" and idx + 1 < len(remaining_argv)):
                            val = a.split("=", 1)[1] if "=" in a else remaining_argv[idx + 1]
                            if "=" not in a:
                                idx += 1
                            if k in lists:
                                lists[k].extend([x.strip() for x in val.split(",") if x.strip()])
                            else:
                                opts[k] = val
                            matched = True
                            break
                    if not matched and not a.startswith("--") and not opts["schicht"]:
                        opts["schicht"] = a
                    idx += 1
                ju.post_schicht_handoff(
                    schicht_name=opts["schicht"], develop_sha=opts["sha"], tier2_mode=opts["tier2-mode"],
                    tier2_status=opts["tier2-status"], delivered=lists["delivered"], delivered_sp=opts["sp"],
                    wip=lists["wip"], apk_status=opts["apk"], archived_453=int(opts["archived-453"] or 0),
                    blockers=lists["blockers"], target_week=opts["week"], role=active_role,
                    sprint_id=opts["sprint-id"], metrics_cache_path=opts["metrics-cache"],
                    write_default_cache=True,
                )
            elif cmd in ("ensure-weekly-reviews", "ensure_weekly_reviews", "ensure-weekly-review", "ensure_weekly_review"):
                force = "--force" in remaining_argv
                claude_comp = True if "--claude-completion" in remaining_argv else (False if "--no-claude-completion" in remaining_argv else None)
                ju.ensure_weekly_reviews(role=active_role, force=force, claude_completion=claude_comp)
                try:
                    repo_root_cli = os.path.abspath(os.path.join(ju._tools_dir, ".."))
                    ju.ensure_prior_week_method_scorecard_recorded(repo_root=repo_root_cli, role=active_role)
                except Exception as exc:
                    print(f"Warning: Failed to backfill prior-week method scorecard during ensure-weekly-reviews: {exc}", file=sys.stderr)
            elif cmd in ("draw-weekly-qa-sample", "draw_weekly_qa_sample"):
                _run_draw_weekly_qa_sample_cli(remaining_argv, active_role=active_role)
            elif cmd in ("ensure-claude-completion-reviews", "ensure_claude_completion_reviews", "claude-completion-reviews"):
                domains_arg = []
                limit_arg = None
                dry_run_arg = "--dry-run" in remaining_argv
                rank_top_arg = "--rank-top" in remaining_argv
                idx = 1
                while idx < len(remaining_argv):
                    a = remaining_argv[idx]
                    if a.startswith("--domain="):
                        domains_arg.append(a.split("=", 1)[1])
                    elif a == "--domain" and idx + 1 < len(remaining_argv):
                        domains_arg.append(remaining_argv[idx + 1])
                        idx += 1
                    elif a.startswith("--limit="):
                        limit_arg = int(a.split("=", 1)[1])
                    elif a == "--limit" and idx + 1 < len(remaining_argv):
                        limit_arg = int(remaining_argv[idx + 1])
                        idx += 1
                    idx += 1
                res = ju.ensure_claude_completion_review_tickets(
                    role=active_role,
                    domains=domains_arg or None,
                    limit=limit_arg,
                    dry_run=dry_run_arg,
                    rank_top=rank_top_arg,
                )
                print(json.dumps(res, indent=2, ensure_ascii=False))
            elif cmd in ("post-hoc-rereview-next", "post_hoc_rereview_next"):
                limit_arg = None
                prio_arg = None
                as_json = "--json" in remaining_argv
                idx = 1
                while idx < len(remaining_argv):
                    a = remaining_argv[idx]
                    if a.startswith("--limit="):
                        limit_arg = int(a.split("=", 1)[1])
                    elif a == "--limit" and idx + 1 < len(remaining_argv):
                        limit_arg = int(remaining_argv[idx + 1])
                        idx += 1
                    elif a.startswith("--priority="):
                        prio_arg = a.split("=", 1)[1]
                    elif a == "--priority" and idx + 1 < len(remaining_argv):
                        prio_arg = remaining_argv[idx + 1]
                        idx += 1
                    idx += 1
                items = ju.get_next_post_hoc_rereview_items(limit=limit_arg, priority=prio_arg)
                if as_json:
                    print(json.dumps(items, indent=2, ensure_ascii=False))
                else:
                    for it in items:
                        print(f"{it['priority']} | {it['ticket']} | {it['squash_sha']} | {it['resolved']} | {it['summary']}")
            elif cmd in ("post-hoc-rereview-complete", "post_hoc_rereview_complete") and len(remaining_argv) >= 2:
                t_key = remaining_argv[1]
                conv_arg = None
                pm_arg = None
                defects_arg = 0
                followups_arg = None
                idx = 2
                while idx < len(remaining_argv):
                    a = remaining_argv[idx]
                    if a.startswith("--conv-id="):
                        conv_arg = a.split("=", 1)[1]
                    elif a == "--conv-id" and idx + 1 < len(remaining_argv):
                        conv_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--plan-model="):
                        pm_arg = a.split("=", 1)[1]
                    elif a == "--plan-model" and idx + 1 < len(remaining_argv):
                        pm_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--defects="):
                        defects_arg = int(a.split("=", 1)[1])
                    elif a == "--defects" and idx + 1 < len(remaining_argv):
                        defects_arg = int(remaining_argv[idx + 1])
                        idx += 1
                    elif a.startswith("--followups="):
                        followups_arg = a.split("=", 1)[1]
                    elif a == "--followups" and idx + 1 < len(remaining_argv):
                        followups_arg = remaining_argv[idx + 1]
                        idx += 1
                    idx += 1
                try:
                    res = ju.record_post_hoc_rereview_completion(
                        t_key,
                        conv_id=conv_arg,
                        plan_model=pm_arg,
                        defects=defects_arg,
                        followups=followups_arg,
                    )
                    print(json.dumps(res, indent=2, ensure_ascii=False))
                except Exception as exc:
                    print(f"Error: {exc}", file=sys.stderr)
                    sys.exit(1)
            elif cmd in ("add-label", "add_label") and len(remaining_argv) == 3:
                ju.add_label(remaining_argv[1], remaining_argv[2], role=active_role)
            elif cmd in ("link-issue", "link_issue") and len(remaining_argv) in (3, 4):
                lt = remaining_argv[3] if len(remaining_argv) == 4 else "Relates"
                ju.link_issues(remaining_argv[1], remaining_argv[2], link_type=lt, role=active_role)
            elif cmd in ("pack-sprint", "pack_sprint") and len(remaining_argv) >= 2:
                t_sprint = remaining_argv[1]
                pack_kwargs = _parse_pack_sprint_cli_args(remaining_argv[2:])
                ju.pack_sprint_from_po_queue(t_sprint, role=active_role, **pack_kwargs)
            elif cmd in ("return-unstarted", "return_unstarted"):
                s_arg = remaining_argv[1] if len(remaining_argv) >= 2 else None
                ju.return_unstarted_to_po_queue(sprint_arg=s_arg, role=active_role)
            elif cmd in ("swap-po-queue", "swap_po_queue") and len(remaining_argv) == 2:
                ju.swap_future_sprint_keep_po_queue_last(remaining_argv[1], role=active_role)
            elif cmd in ("carryover-wip", "carryover_wip") and len(remaining_argv) == 3:
                ju.carryover_wip_to_sprint(remaining_argv[1], remaining_argv[2], role=active_role)
            elif cmd in ("archive-po-acceptance", "archive_po_acceptance"):
                s_arg = remaining_argv[1] if len(remaining_argv) >= 2 else None
                ju.archive_po_acceptance(sprint_arg=s_arg, role=active_role)
            elif cmd in ("route-po-action", "route_po_action") and len(remaining_argv) == 2:
                ju.route_to_po_action_queue(remaining_argv[1], role=active_role)
            elif cmd in ("defer-systemtest", "defer_systemtest") and len(remaining_argv) == 2:
                ju.defer_to_systemtest_queue(remaining_argv[1], role=active_role)
            elif cmd == "show" and len(remaining_argv) == 2:
                ju.show_issue(remaining_argv[1], role=active_role)
            elif cmd in ("set-points", "set_points") and len(remaining_argv) == 3:
                ju.set_story_points(remaining_argv[1], remaining_argv[2], role=active_role)
            elif cmd in ("set-tier", "set_tier") and len(remaining_argv) >= 3:
                opts, _ = _parse_cli_opts(remaining_argv[3:], ("--reason",), ("--po-override",))
                ju.set_risk_tier(remaining_argv[1], remaining_argv[2], po_override=opts["--po-override"], reason=opts["--reason"], role=active_role)
            elif cmd in ("backfill-tier-field", "backfill_tier_field", "--backfill-tier-field"):
                ju.backfill_risk_tier_field(dry_run=("--dry-run" in remaining_argv[1:]), role=active_role)
            elif cmd == "status" and len(remaining_argv) == 2:
                ju.print_status(remaining_argv[1], role=active_role)
            elif cmd == "check-gate" and len(remaining_argv) == 2:
                ju.check_gate(remaining_argv[1], role=active_role)
            elif cmd in ("submit-tier-c", "submit_tier_c") and len(remaining_argv) == 3:
                ju.submit_tier_c(remaining_argv[1], remaining_argv[2], role=active_role)
            elif cmd in ("submit-stage", "submit_stage") and len(remaining_argv) >= 4:
                opts, pos = _parse_cli_opts(remaining_argv[3:], ("--summary", "--author"), ("--bypass-authorship",))
                ju.submit_stage(remaining_argv[1], remaining_argv[2], (pos[0] if pos else ""), summary_override=opts["--summary"], role=active_role, author=opts["--author"], bypass_authorship=opts["--bypass-authorship"])
            elif cmd in ("gate-verdict", "gate_verdict") and len(remaining_argv) >= 4:
                opts, pos = _parse_cli_opts(remaining_argv[3:], ("--severity",), ("--file-escape-bug",))
                ju._require_agent2_role(active_role, "issuing Gate 1-5 verdicts via gate-verdict")
                ju.gate_verdict(remaining_argv[1], remaining_argv[2], (pos[0] if pos else ""), role=active_role, file_escape_bug=opts["--file-escape-bug"], escape_severity=opts["--severity"] or "major")
            elif cmd in ("resolve-bug", "resolve_bug") and len(remaining_argv) >= 3:
                opts, _ = _parse_cli_opts(remaining_argv[3:], ("--duplicate-of", "--reason"), ("--no-advance",))
                ju.resolve_bug(remaining_argv[1], remaining_argv[2], duplicate_of=opts["--duplicate-of"], reason=opts["--reason"], role=active_role, advance_to_human=(not opts["--no-advance"]))
            elif cmd in ("file-process-escape", "file_process_escape") and len(remaining_argv) >= 3:
                opts, _ = _parse_cli_opts(remaining_argv[3:], ("--severity", "--source", "--ticket", "--parent"))
                ju.create_process_escape_bug(remaining_argv[1], remaining_argv[2], severity=opts["--severity"] or "major", source=opts["--source"] or "tier2", ticket_key=opts["--ticket"], parent_epic=opts["--parent"] or "ATT-232", role=active_role)
            elif cmd in ("final-review-verdict", "final_review_verdict") and len(remaining_argv) >= 4:
                ju._require_agent2_role(active_role, "issuing Stage 6 verdicts via final-review-verdict")
                ju.final_review_verdict(role=active_role, **ju.parse_final_review_verdict_cli_args(remaining_argv))
            elif cmd == "versions":
                ju.list_versions(role=active_role)
            elif cmd in ("set-fixversion", "set-fix-version") and len(remaining_argv) >= 3:
                opts, pos = _parse_cli_opts(remaining_argv[3:], ("--comment",), ("--no-comment",))
                ju.set_fix_version(remaining_argv[1], remaining_argv[2], role=active_role, comment=(opts["--comment"] if opts["--comment"] is not None else (pos[0] if pos else None)), require_comment=(not opts["--no-comment"]))
            elif cmd == "update" and len(remaining_argv) == 4 and remaining_argv[2] in ("--fix-version", "--fixversion"):
                ju.set_fix_version(remaining_argv[1], remaining_argv[3], role=active_role)
            elif cmd == "update" and len(remaining_argv) == 3 and (remaining_argv[2].startswith("--fix-version=") or remaining_argv[2].startswith("--fixversion=")):
                ju.set_fix_version(remaining_argv[1], remaining_argv[2].split("=", 1)[1], role=active_role)
            elif cmd in ("clear-fixversion", "clear-fix-version") and len(remaining_argv) == 2:
                ju.set_fix_version(remaining_argv[1], "none", role=active_role)
            elif cmd == "download" and len(remaining_argv) == 3:
                ju.download_attachment(remaining_argv[1], remaining_argv[2], role=active_role)
            elif cmd == "download-all" and len(remaining_argv) == 2:
                ju.download_all_attachments(remaining_argv[1], role=active_role)
            elif cmd in ("upload", "upload-attachment", "attach") and len(remaining_argv) == 3:
                ju.upload_attachment(remaining_argv[1], remaining_argv[2], role=active_role)
            elif cmd == "move" and (len(remaining_argv) == 3 or (len(remaining_argv) == 4 and "--force" in remaining_argv)):
                ju.cmd_move(remaining_argv[1], remaining_argv[2], role=active_role, force=("--force" in remaining_argv))
            elif (cmd == "comment" or cmd == "add-comment") and len(remaining_argv) == 3:
                ju.add_comment(remaining_argv[1], remaining_argv[2], role=active_role)
            elif cmd == "search" and len(remaining_argv) == 2:
                ju.search_issues(remaining_argv[1], role=active_role)
            elif cmd == "update-desc" and len(remaining_argv) == 3:
                ju.update_issue_description(remaining_argv[1], remaining_argv[2], role=active_role)
            elif cmd == "update-summary" and len(remaining_argv) == 3:
                ju.update_issue_summary(remaining_argv[1], remaining_argv[2], role=active_role)
            elif cmd == "set-parent" and len(remaining_argv) == 3:
                ju.set_parent(remaining_argv[1], remaining_argv[2], role=active_role)
            elif cmd == "assign" and len(remaining_argv) == 3:
                ju.assign_issue(remaining_argv[1], remaining_argv[2], role=active_role)
            elif cmd == "rank-top" and len(remaining_argv) == 2:
                ju.rank_at_top_of_backlog(remaining_argv[1], role=active_role)
            elif cmd == "create-subtask" and len(remaining_argv) >= 4:
                # Parse optional flags
                add_sprint = False
                filtered_args = []
                for arg in remaining_argv[1:]:
                    if arg == "--add-to-sprint":
                        add_sprint = True
                    elif arg.startswith("--fixversion") or arg.startswith("--fix-version"):
                        print("Error: Sub-tasks must not get a solution ('Lösungsversion') assigned! (Governance mandate)", file=sys.stderr)
                        sys.exit(1)
                    else:
                        filtered_args.append(arg)

                if len(filtered_args) < 3:
                    print("Usage: create-subtask PARENT_KEY SUMMARY DESC [--add-to-sprint]", file=sys.stderr)
                    sys.exit(1)

                parent_k = filtered_args[0]
                summ = filtered_args[1]
                desc = filtered_args[2]

                # Default subtask creation role to coordinator unless explicitly overridden
                subtask_role = active_role if active_role != "agent1" or "--as" in sys.argv or any(a.startswith("--as=") for a in sys.argv) or os.environ.get("JIRA_ACTOR") else "coordinator"
                ju.create_subtask(parent_k, summ, desc, role=subtask_role, add_to_sprint=add_sprint)
            elif cmd == "create-issue" and len(remaining_argv) >= 3:
                add_sprint = False
                rank_top = True
                fix_ver = None
                priority_arg = None
                labels_arg = None
                points_arg = None
                severity_arg = None
                tier_arg = None
                color_arg = None
                follow_up_arg = None
                beifang_arg = None
                window_days_arg = ju.DEFAULT_ACCEPTANCE_REVERT_WINDOW_DAYS
                explicit_type = None
                explicit_parent = None
                explicit_summary = None
                explicit_desc = None
                filtered_args = []
                idx = 1
                while idx < len(remaining_argv):
                    arg = remaining_argv[idx]
                    if arg == "--add-to-sprint":
                        if active_role in ("agent1", "agent2", "coordinator"):
                            print("Error: Agents must not move tickets to sprints! Only the human user assigns tickets to sprints during Sprint-Start Screening.", file=sys.stderr)
                            sys.exit(1)
                        add_sprint = True
                    elif arg == "--bottom":
                        rank_top = False
                    elif arg == "--top":
                        rank_top = True
                    elif arg.startswith("--fixversion=") or arg.startswith("--fix-version="):
                        if active_role in ("agent1", "agent2", "coordinator"):
                            print("Error: Tickets must not get a solution ('Lösungsversion') assigned at creation time! Mandate: 'Add version when ticket is finished, not when started' (Rule 19).", file=sys.stderr)
                            sys.exit(1)
                        fix_ver = arg.split("=", 1)[1]
                    elif arg.startswith("--priority="):
                        priority_arg = arg.split("=", 1)[1]
                    elif arg.startswith("--labels="):
                        labels_arg = arg.split("=", 1)[1]
                    elif arg.startswith("--points=") or arg.startswith("--story-points="):
                        points_arg = arg.split("=", 1)[1]
                    elif arg in ("--points", "--story-points") and idx + 1 < len(remaining_argv):
                        points_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif arg.startswith("--severity="):
                        severity_arg = arg.split("=", 1)[1]
                    elif arg == "--severity" and idx + 1 < len(remaining_argv):
                        severity_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif arg.startswith("--tier="):
                        tier_arg = arg.split("=", 1)[1]
                    elif arg == "--tier" and idx + 1 < len(remaining_argv):
                        tier_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif arg.startswith("--color="):
                        color_arg = arg.split("=", 1)[1]
                    elif arg == "--color" and idx + 1 < len(remaining_argv):
                        color_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif arg.startswith("--summary="):
                        explicit_summary = arg.split("=", 1)[1]
                    elif arg == "--summary" and idx + 1 < len(remaining_argv):
                        explicit_summary = remaining_argv[idx + 1]
                        idx += 1
                    elif arg.startswith("--description=") or arg.startswith("--desc="):
                        explicit_desc = arg.split("=", 1)[1]
                    elif arg in ("--description", "--desc") and idx + 1 < len(remaining_argv):
                        explicit_desc = remaining_argv[idx + 1]
                        idx += 1
                    elif arg.startswith("--type=") or arg.startswith("--issuetype="):
                        explicit_type = arg.split("=", 1)[1]
                    elif arg in ("--type", "--issuetype") and idx + 1 < len(remaining_argv):
                        explicit_type = remaining_argv[idx + 1]
                        idx += 1
                    elif arg.startswith("--parent=") or arg.startswith("--epic="):
                        explicit_parent = arg.split("=", 1)[1]
                    elif arg in ("--parent", "--epic") and idx + 1 < len(remaining_argv):
                        explicit_parent = remaining_argv[idx + 1]
                        idx += 1
                    elif arg.startswith("--follow-up-of="):
                        follow_up_arg = arg.split("=", 1)[1]
                    elif arg == "--follow-up-of" and idx + 1 < len(remaining_argv):
                        follow_up_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif arg.startswith("--beifang-of="):
                        beifang_arg = arg.split("=", 1)[1]
                    elif arg == "--beifang-of" and idx + 1 < len(remaining_argv):
                        beifang_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif arg.startswith("--acceptance-window-days="):
                        window_days_arg = int(arg.split("=", 1)[1])
                    elif arg == "--acceptance-window-days" and idx + 1 < len(remaining_argv):
                        window_days_arg = int(remaining_argv[idx + 1])
                        idx += 1
                    else:
                        filtered_args.append(arg)
                    idx += 1

                if follow_up_arg and beifang_arg:
                    print(
                        "Error: --follow-up-of and --beifang-of are mutually exclusive; specify only one.",
                        file=sys.stderr,
                    )
                    sys.exit(1)

                summary = explicit_summary if explicit_summary else (filtered_args[0] if len(filtered_args) >= 1 else None)
                desc = explicit_desc if explicit_desc else (filtered_args[1] if len(filtered_args) >= 2 else (filtered_args[0] if explicit_summary and len(filtered_args) >= 1 else None))
                if not summary or not desc:
                    print("Usage: create-issue SUMMARY DESC [TYPE_ID|Bug|Feature|Verbesserung] [PARENT_KEY] [--type=...] [--parent=...] [--follow-up-of=KEY | --beifang-of=KEY] [--bottom] [--priority=PRIORITY] [--labels=L1,L2] [--points=N] [--severity=critical|major|minor|cosmetic]", file=sys.stderr)
                    sys.exit(1)

                pos_offset = (0 if explicit_summary else 1) + (0 if explicit_desc else 1)
                type_id = explicit_type if explicit_type else (filtered_args[pos_offset] if len(filtered_args) > pos_offset else "10008")
                parent = explicit_parent if explicit_parent else (filtered_args[pos_offset + 1] if len(filtered_args) > pos_offset + 1 else None)
                ju.create_issue(summary, desc, type_id, parent, role=active_role, add_to_sprint=add_sprint, fix_version=fix_ver, priority=priority_arg, labels=labels_arg, rank_top=rank_top, points=points_arg, severity=severity_arg, follow_up_of=follow_up_arg, beifang_of=beifang_arg, acceptance_window_days=window_days_arg, tier=tier_arg, epic_color=color_arg)
            elif cmd in ("recalculate-living-docs", "recalc-docs"):
                ju.recalculate_master_index_tables()
            elif cmd in ("sprint-metrics", "sprint_metrics"):
                sprint_arg = None
                record = False
                post_to_retro = False
                weekly_rollup = True
                backfill = None
                backfill_week = None
                force_backfill = False
                refresh_ha = False
                repo_root_arg = None
                allow_detached_arg = False
                idx = 1
                while idx < len(remaining_argv):
                    a = remaining_argv[idx]
                    if a == "--record":
                        record = True
                    elif a in ("--post-to-retro", "--retro"):
                        post_to_retro = True
                    elif a == "--no-weekly-rollup":
                        weekly_rollup = False
                    elif a in ("--refresh-human-acceptance", "--backfill-human-acceptance"):
                        refresh_ha = True
                    elif a == "--allow-detached":
                        allow_detached_arg = True
                    elif a.startswith("--repo-root="):
                        repo_root_arg = a.split("=", 1)[1]
                    elif a == "--repo-root" and idx + 1 < len(remaining_argv):
                        repo_root_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--sprint="):
                        sprint_arg = a.split("=", 1)[1]
                    elif a == "--sprint" and idx + 1 < len(remaining_argv):
                        sprint_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--backfill="):
                        backfill = a.split("=", 1)[1]
                    elif a == "--backfill" and idx + 1 < len(remaining_argv):
                        backfill = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--backfill-week="):
                        backfill_week = a.split("=", 1)[1]
                    elif a == "--backfill-week" and idx + 1 < len(remaining_argv):
                        backfill_week = remaining_argv[idx + 1]
                        idx += 1
                    elif a == "--force":
                        force_backfill = True
                    elif not a.startswith("--") and not sprint_arg:
                        sprint_arg = a
                    idx += 1
                try:
                    ju.cmd_sprint_metrics(
                        sprint_arg=sprint_arg,
                        record=record,
                        post_to_retro=post_to_retro,
                        backfill=backfill,
                        backfill_week=backfill_week,
                        force=force_backfill,
                        role=active_role,
                        weekly_rollup=weekly_rollup,
                        refresh_human_acceptance=refresh_ha,
                        repo_root=repo_root_arg,
                        allow_detached=allow_detached_arg,
                    )
                except ValueError as err:
                    print(str(err), file=sys.stderr)
                    sys.exit(1)
            elif cmd in ("export-gates", "export_gates"):
                sprint_arg = None
                out_arg = None
                idx = 1
                while idx < len(remaining_argv):
                    a = remaining_argv[idx]
                    if a.startswith("--sprint="):
                        sprint_arg = a.split("=", 1)[1]
                    elif a == "--sprint" and idx + 1 < len(remaining_argv):
                        sprint_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--out="):
                        out_arg = a.split("=", 1)[1]
                    elif a == "--out" and idx + 1 < len(remaining_argv):
                        out_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif not a.startswith("--") and not sprint_arg:
                        sprint_arg = a
                    idx += 1
                ju.export_gates(sprint_arg=sprint_arg, out_path=out_arg, role=active_role)
            elif cmd in ("export-test-evidence", "export_test_evidence"):
                opts = {k: None for k in (
                    "sprint", "release", "target", "out-dir", "test-results-dir", "repo-root",
                    "snapshot-to", "commit", "min-tests", "lint-status", "lint-errors",
                    "lint-seconds", "lint-baseline",
                )}
                bool_flags = {"--archive-batch": False, "--fresh-batches": False, "--no-preserve-batches": False,
                              "--allow-failure": False, "--no-kover": False, "--force": False}
                merge_dirs_arg, lint_xml_arg, idx = [], [], 1
                while idx < len(remaining_argv):
                    a = remaining_argv[idx]
                    flag, eq_val = (a.split("=", 1)[0], a.split("=", 1)[1]) if "=" in a else (a, None)
                    if flag in ("--merge-results-dir", "--batch-dir", "--lint-xml") and (eq_val is not None or idx + 1 < len(remaining_argv)):
                        val = eq_val if eq_val is not None else remaining_argv[idx + 1]
                        idx += 0 if eq_val is not None else 1
                        (lint_xml_arg if flag == "--lint-xml" else merge_dirs_arg).append(val)
                    elif flag.lstrip("-") in opts and (eq_val is not None or idx + 1 < len(remaining_argv)):
                        val = eq_val if eq_val is not None else remaining_argv[idx + 1]
                        idx += 0 if eq_val is not None else 1
                        opts[flag.lstrip("-")] = val
                    elif a in bool_flags:
                        bool_flags[a] = True
                    elif a.startswith("--"):
                        print(f"Error: Unknown export-test-evidence flag '{a}'.", file=sys.stderr)
                        sys.exit(1)
                    elif not opts["sprint"] and not opts["release"] and not opts["target"]:
                        opts["sprint"] = a
                    idx += 1
                try:
                    eff_min = None if (opts["snapshot-to"] or bool_flags["--archive-batch"]) else (
                        100 if opts["min-tests"] is None else int(opts["min-tests"])
                    )
                    ju.export_test_evidence(
                        sprint_arg=opts["sprint"], release_arg=opts["release"], target_arg=opts["target"],
                        out_dir=opts["out-dir"], test_results_dir=opts["test-results-dir"],
                        skip_kover=bool_flags["--no-kover"], role=active_role,
                        merge_results_dirs=merge_dirs_arg or None, min_tests=eff_min,
                        allow_failure=bool_flags["--allow-failure"], snapshot_to=opts["snapshot-to"],
                        archive_batch=bool_flags["--archive-batch"],
                        preserve_batches=not bool_flags["--no-preserve-batches"],
                        fresh_batches=bool_flags["--fresh-batches"], commit_sha=opts["commit"],
                        repo_root=opts["repo-root"], force=bool_flags["--force"],
                        lint_status=opts["lint-status"], lint_errors=opts["lint-errors"],
                        lint_seconds=opts["lint-seconds"], lint_xml_paths=lint_xml_arg or None,
                        lint_baseline_path=opts["lint-baseline"],
                    )
                except ValueError as err:
                    print(f"Error: {err}", file=sys.stderr)
                    sys.exit(1)
            elif cmd in ("qa-audit", "qa_audit"):
                qa_opts = ju.parse_qa_audit_cli_args(remaining_argv)
                try:
                    ju.qa_audit(role=active_role, **qa_opts)
                except ValueError as err:
                    print(str(err), file=sys.stderr)
                    sys.exit(1)
            elif cmd in ("record-review", "record_review"):
                sprint_arg = None
                ticket_arg = None
                reviewer_arg = None
                review_type_arg = None
                vendor_arg = None
                model_arg = None
                version_arg = None
                scope_arg = None
                verdict_arg = None
                findings_arg = None
                out_arg = None
                idx = 1
                while idx < len(remaining_argv):
                    a = remaining_argv[idx]
                    if a.startswith("--sprint="):
                        sprint_arg = a.split("=", 1)[1]
                    elif a == "--sprint" and idx + 1 < len(remaining_argv):
                        sprint_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--ticket="):
                        ticket_arg = a.split("=", 1)[1]
                    elif a == "--ticket" and idx + 1 < len(remaining_argv):
                        ticket_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--reviewer="):
                        reviewer_arg = a.split("=", 1)[1]
                    elif a == "--reviewer" and idx + 1 < len(remaining_argv):
                        reviewer_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--review-type="):
                        review_type_arg = a.split("=", 1)[1]
                    elif a == "--review-type" and idx + 1 < len(remaining_argv):
                        review_type_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--vendor="):
                        vendor_arg = a.split("=", 1)[1]
                    elif a == "--vendor" and idx + 1 < len(remaining_argv):
                        vendor_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--model="):
                        model_arg = a.split("=", 1)[1]
                    elif a == "--model" and idx + 1 < len(remaining_argv):
                        model_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--version="):
                        version_arg = a.split("=", 1)[1]
                    elif a == "--version" and idx + 1 < len(remaining_argv):
                        version_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--scope="):
                        scope_arg = a.split("=", 1)[1]
                    elif a == "--scope" and idx + 1 < len(remaining_argv):
                        scope_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--verdict="):
                        verdict_arg = a.split("=", 1)[1]
                    elif a == "--verdict" and idx + 1 < len(remaining_argv):
                        verdict_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--findings="):
                        findings_arg = a.split("=", 1)[1]
                    elif a == "--findings" and idx + 1 < len(remaining_argv):
                        findings_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--out="):
                        out_arg = a.split("=", 1)[1]
                    elif a == "--out" and idx + 1 < len(remaining_argv):
                        out_arg = remaining_argv[idx + 1]
                        idx += 1
                    idx += 1
                try:
                    ju.record_review(
                        sprint_arg=sprint_arg,
                        ticket_key=ticket_arg,
                        reviewer=reviewer_arg,
                        review_type=review_type_arg,
                        vendor=vendor_arg,
                        model=model_arg,
                        version=version_arg,
                        scope=scope_arg,
                        verdict=verdict_arg,
                        findings=findings_arg,
                        out_path=out_arg,
                        role=active_role,
                    )
                except ValueError as err:
                    print(f"Error: {err}", file=sys.stderr)
                    sys.exit(1)
            elif cmd == "add-to-sprint" and len(remaining_argv) == 2:
                if active_role in ("agent1", "agent2", "coordinator"):
                    print("Error: Agents must not move tickets to sprints! Only the human user assigns tickets to sprints during Sprint-Start Screening.", file=sys.stderr)
                    sys.exit(1)
                ju.add_to_active_sprint(remaining_argv[1], role=active_role)
            elif cmd in ("reserve-id", "reserve_id") and len(remaining_argv) >= 4:
                domain_arg = remaining_argv[1]
                type_arg = remaining_argv[2]
                ticket_arg = remaining_argv[3]
                count_arg = 1
                id_arg = None
                ttl_arg = 7
                ldir_arg = None
                idx = 4
                while idx < len(remaining_argv):
                    a = remaining_argv[idx]
                    if a.startswith("--count="):
                        count_arg = int(a.split("=", 1)[1])
                    elif a == "--count" and idx + 1 < len(remaining_argv):
                        count_arg = int(remaining_argv[idx + 1])
                        idx += 1
                    elif a.startswith("--id="):
                        id_arg = a.split("=", 1)[1]
                    elif a == "--id" and idx + 1 < len(remaining_argv):
                        id_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--ttl-days="):
                        ttl_arg = int(a.split("=", 1)[1])
                    elif a == "--ttl-days" and idx + 1 < len(remaining_argv):
                        ttl_arg = int(remaining_argv[idx + 1])
                        idx += 1
                    elif a.startswith("--ledger-dir="):
                        ldir_arg = a.split("=", 1)[1]
                    elif a == "--ledger-dir" and idx + 1 < len(remaining_argv):
                        ldir_arg = remaining_argv[idx + 1]
                        idx += 1
                    idx += 1
                try:
                    allocated = ju.reserve_id(
                        domain_arg,
                        type_arg,
                        ticket_arg,
                        count=count_arg,
                        specific_id=id_arg,
                        ttl_days=ttl_arg,
                        ledger_dir=ldir_arg,
                    )
                    print(f"RESERVED: {', '.join(allocated)}")
                except Exception as e:
                    print(f"Error: {e}", file=sys.stderr)
                    sys.exit(1)
            elif cmd in ("release-id", "release_id") and len(remaining_argv) >= 2:
                ticket_arg = remaining_argv[1]
                id_arg = None
                ldir_arg = None
                idx = 2
                while idx < len(remaining_argv):
                    a = remaining_argv[idx]
                    if a.startswith("--ledger-dir="):
                        ldir_arg = a.split("=", 1)[1]
                    elif a == "--ledger-dir" and idx + 1 < len(remaining_argv):
                        ldir_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif not a.startswith("--") and id_arg is None:
                        id_arg = a
                    idx += 1
                try:
                    rel = ju.release_id(ticket_arg, id_str=id_arg, ledger_dir=ldir_arg)
                    print(f"RELEASED: {len(rel)} reservation(s) for {ticket_arg}")
                except Exception as e:
                    print(f"Error: {e}", file=sys.stderr)
                    sys.exit(1)
            elif cmd in ("list-reservations", "list_reservations"):
                dom_arg = None
                tkt_arg = None
                ldir_arg = None
                as_json = "--json" in remaining_argv
                idx = 1
                while idx < len(remaining_argv):
                    a = remaining_argv[idx]
                    if a.startswith("--domain="):
                        dom_arg = a.split("=", 1)[1]
                    elif a == "--domain" and idx + 1 < len(remaining_argv):
                        dom_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--ticket="):
                        tkt_arg = a.split("=", 1)[1]
                    elif a == "--ticket" and idx + 1 < len(remaining_argv):
                        tkt_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--ledger-dir="):
                        ldir_arg = a.split("=", 1)[1]
                    elif a == "--ledger-dir" and idx + 1 < len(remaining_argv):
                        ldir_arg = remaining_argv[idx + 1]
                        idx += 1
                    idx += 1
                try:
                    res_list = ju.list_reservations(domain=dom_arg, ticket=tkt_arg, ledger_dir=ldir_arg)
                    if as_json:
                        print(json.dumps(res_list, indent=2))
                    else:
                        if not res_list:
                            print("No active reservations found.")
                        else:
                            print(f"{'ID':<15} {'Type':<6} {'Domain':<8} {'Ticket':<12} {'Expires At'}")
                            print("-" * 65)
                            for r in res_list:
                                print(f"{r.get('id',''):<15} {r.get('type',''):<6} {r.get('domain',''):<8} {r.get('ticket',''):<12} {r.get('expires_at','')}")
                except Exception as e:
                    print(f"Error: {e}", file=sys.stderr)
                    sys.exit(1)
            elif cmd in ("check-release-acceptance", "check_release_acceptance"):
                from_arg = None
                to_arg = "HEAD"
                repo_arg = None
                as_json = "--json" in remaining_argv
                offline_arg = "--offline" in remaining_argv
                idx = 1
                while idx < len(remaining_argv):
                    a = remaining_argv[idx]
                    if a.startswith("--from-ref="):
                        from_arg = a.split("=", 1)[1]
                    elif a == "--from-ref" and idx + 1 < len(remaining_argv):
                        from_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--to-ref="):
                        to_arg = a.split("=", 1)[1]
                    elif a == "--to-ref" and idx + 1 < len(remaining_argv):
                        to_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--repo-root="):
                        repo_arg = a.split("=", 1)[1]
                    elif a == "--repo-root" and idx + 1 < len(remaining_argv):
                        repo_arg = remaining_argv[idx + 1]
                        idx += 1
                    idx += 1
                ok, report = ju.check_release_acceptance(
                    from_ref=from_arg,
                    to_ref=to_arg,
                    repo_root=repo_arg,
                    role=active_role,
                    print_output=(not as_json),
                    offline=offline_arg,
                )
                if as_json:
                    print(json.dumps(report, indent=2, ensure_ascii=False))
                sys.exit(0 if ok else 1)
            elif cmd in ("revert-verified-reqs", "revert_verified_reqs") and len(remaining_argv) >= 2:
                t_key = remaining_argv[1]
                bug_arg = None
                reason_arg = None
                repo_arg = None
                post_jira = "--post-jira" in remaining_argv
                idx = 2
                while idx < len(remaining_argv):
                    a = remaining_argv[idx]
                    if a.startswith("--bug="):
                        bug_arg = a.split("=", 1)[1]
                    elif a == "--bug" and idx + 1 < len(remaining_argv):
                        bug_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--reason="):
                        reason_arg = a.split("=", 1)[1]
                    elif a == "--reason" and idx + 1 < len(remaining_argv):
                        reason_arg = remaining_argv[idx + 1]
                        idx += 1
                    elif a.startswith("--repo-root="):
                        repo_arg = a.split("=", 1)[1]
                    elif a == "--repo-root" and idx + 1 < len(remaining_argv):
                        repo_arg = remaining_argv[idx + 1]
                        idx += 1
                    idx += 1
                res = ju._auto_revert_verified_specs(t_key, defect_key=bug_arg, reason=reason_arg, repo_root=repo_arg)
                if res is None:
                    sys.exit(1)
                reverted_ids = (res.get("reverted_reqs") or []) + (res.get("reverted_tsts") or [])
                if post_jira and reverted_ids:
                    ju.add_comment(
                        t_key,
                        f"Reverted [Verified] spec(s) to [Implemented] ({res.get('defect_label')}): {', '.join(reverted_ids)} (ATT-9516).",
                        role=active_role,
                    )
                print(json.dumps(res, indent=2, ensure_ascii=False))
                sys.exit(0)
            else:
                print(f"Invalid command or arguments: {' '.join(remaining_argv)}\n\n{USAGE_TEXT}", file=sys.stderr)
                sys.exit(1)
        finally:
            sys.argv = _prev_argv
