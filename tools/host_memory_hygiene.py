#!/usr/bin/env python3
"""
host_memory_hygiene.py - Schichtwechsel language_server RSS/Swap Boundary Guard
& Master Transcript Rotation Telemetry (ATT-10241 / REQ-PRO-150).

Measured-Problem Gate (Rule 8.10):
Created in response to the 2026-12-06/07 overnight OOM outage during
2026-12-06_03_Nacht (10.35 GiB language_server RSS+swap, 12.92 GiB Gradle/Kotlin
daemons+workers, 4.10 GiB idle qemu-system-x86 -> 2h55m thrashing & OOM kill).

Safety invariants:
- Strictly Python 3 standard library only.
- NEVER kills language_server mid-Schicht or from inside an active turn.
- Refuses to write restart_requested.json unless verified IDLE boundary
  (zero active `sprint/*` branches AND valid `schicht_master_state.json` with
  `state == "IDLE"`).
- Handles missing /proc, zero swap, missing/corrupted state JSON, and non-Linux
  environments gracefully without crashing.
"""

from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import re
import subprocess
import sys
import tempfile
from typing import Any, Callable, Dict, List, Optional, Sequence, Tuple

DEFAULT_THRESHOLD_MIB = 4096.0
DEFAULT_PROCESS_NAME = "language_server"
DEFAULT_CACHE_DIR = os.path.expanduser("~/.cache/att_host_hygiene")
DEFAULT_HELPER_MARKER_NAME = "helper_installed"
DEFAULT_TRIGGER_FILENAME = "restart_requested.json"
DEFAULT_SYSTEMD_UNIT = "att-host-hygiene.service"
DEFAULT_MAX_TRANSCRIPT_STEPS = 500
DEFAULT_BRAIN_ROOT = os.path.expanduser("~/.gemini/antigravity/brain")

EXIT_OK = 0
EXIT_REFUSED_NOT_IDLE = 1
EXIT_INVALID_ARGS = 2
EXIT_RESTART_REQUESTED = 10
EXIT_PAUSE_MANUAL_RESTART = 11

_STATUS_KIB_RE = re.compile(r"^(\w+):\s+(\d+)\s+kB\b", re.IGNORECASE)


def _parse_kib_line(line: str, key: str) -> Optional[float]:
    m = _STATUS_KIB_RE.match(line.strip())
    if not m or m.group(1).lower() != key.lower():
        return None
    return float(int(m.group(2))) / 1024.0


def _pid_matches_process(pid_dir: str, process_name: str) -> bool:
    """Return True if /proc/<pid>/comm or argv[0] basename matches process_name."""
    comm_path = os.path.join(pid_dir, "comm")
    try:
        with open(comm_path, "r", encoding="utf-8", errors="replace") as fh:
            comm = fh.read().strip()
        if comm == process_name:
            return True
    except OSError:
        pass

    cmdline_path = os.path.join(pid_dir, "cmdline")
    try:
        with open(cmdline_path, "rb") as fh:
            raw = fh.read()
        if raw:
            argv0 = raw.split(b"\x00", 1)[0].decode("utf-8", errors="replace").strip()
            if argv0 and os.path.basename(argv0) == process_name:
                return True
    except OSError:
        pass
    return False


def read_process_memory_mib(
    proc_root: str = "/proc",
    process_name: str = DEFAULT_PROCESS_NAME,
) -> Dict[str, Any]:
    """
    Sum VmRSS + VmSwap (in MiB) across all PIDs matching `process_name` under `proc_root`.
    Gracefully handles missing /proc (non-Linux) or transient exiting PIDs.
    """
    if not proc_root or not os.path.isdir(proc_root):
        return {
            "proc_available": False,
            "process_name": process_name,
            "pids": [],
            "rss_mib": 0.0,
            "swap_mib": 0.0,
            "total_mib": 0.0,
            "per_pid": [],
        }

    pids: List[int] = []
    per_pid: List[Dict[str, Any]] = []
    total_rss = 0.0
    total_swap = 0.0

    try:
        entries = os.listdir(proc_root)
    except OSError:
        entries = []

    for entry in entries:
        if not entry.isdigit():
            continue
        pid = int(entry)
        pid_dir = os.path.join(proc_root, entry)
        if not _pid_matches_process(pid_dir, process_name):
            continue

        status_path = os.path.join(pid_dir, "status")
        try:
            with open(status_path, "r", encoding="utf-8", errors="replace") as fh:
                lines = fh.readlines()
        except OSError:
            continue

        rss_mib = 0.0
        swap_mib = 0.0
        for line in lines:
            rss_val = _parse_kib_line(line, "VmRSS")
            if rss_val is not None:
                rss_mib = rss_val
                continue
            swap_val = _parse_kib_line(line, "VmSwap")
            if swap_val is not None:
                swap_mib = swap_val

        pids.append(pid)
        total_rss += rss_mib
        total_swap += swap_mib
        per_pid.append(
            {
                "pid": pid,
                "rss_mib": round(rss_mib, 2),
                "swap_mib": round(swap_mib, 2),
                "total_mib": round(rss_mib + swap_mib, 2),
            }
        )

    pids.sort()
    per_pid.sort(key=lambda item: item["pid"])
    return {
        "proc_available": True,
        "process_name": process_name,
        "pids": pids,
        "rss_mib": round(total_rss, 2),
        "swap_mib": round(total_swap, 2),
        "total_mib": round(total_rss + total_swap, 2),
        "per_pid": per_pid,
    }


def read_host_mem_available_mib(proc_root: str = "/proc") -> Optional[float]:
    """Read MemAvailable from <proc_root>/meminfo in MiB, or None if unavailable."""
    meminfo_path = os.path.join(proc_root, "meminfo") if proc_root else ""
    if not meminfo_path or not os.path.isfile(meminfo_path):
        return None
    try:
        with open(meminfo_path, "r", encoding="utf-8", errors="replace") as fh:
            for line in fh:
                val = _parse_kib_line(line, "MemAvailable")
                if val is not None:
                    return round(val, 2)
    except OSError:
        return None
    return None


def list_active_sprint_branches(
    repo_root: str = ".",
    runner: Optional[Callable[..., Any]] = None,
) -> Tuple[bool, List[str], Optional[str]]:
    """Return (ok, sprint_branches, error_message) via `git branch --list sprint/*`."""
    run_fn = runner or subprocess.run
    try:
        res = run_fn(
            ["git", "-C", repo_root, "branch", "--list", "sprint/*"],
            capture_output=True,
            text=True,
            timeout=10,
        )
    except Exception as exc:
        return False, [], f"git_branch_check_failed:{exc}"

    if getattr(res, "returncode", 1) != 0:
        err = (getattr(res, "stderr", "") or getattr(res, "stdout", "") or "git_error").strip()
        return False, [], f"git_branch_check_failed:{err}"

    branches: List[str] = []
    for raw in (getattr(res, "stdout", "") or "").splitlines():
        cleaned = raw.lstrip("*+ ").strip()
        if cleaned:
            branches.append(cleaned)
    return True, branches, None


def get_develop_short_sha(
    repo_root: str = ".",
    runner: Optional[Callable[..., Any]] = None,
) -> Optional[str]:
    """Best-effort short SHA for `develop` (falling back to HEAD)."""
    run_fn = runner or subprocess.run
    for ref in ("develop", "HEAD"):
        try:
            res = run_fn(
                ["git", "-C", repo_root, "rev-parse", "--short", ref],
                capture_output=True,
                text=True,
                timeout=5,
            )
            if getattr(res, "returncode", 1) == 0:
                sha = (getattr(res, "stdout", "") or "").strip()
                if sha:
                    return sha
        except Exception:
            pass
    return None


def read_master_state(state_file: Optional[str]) -> Tuple[bool, Optional[Dict[str, Any]], str]:
    """Read and validate schicht_master_state.json; fail closed on missing/corrupted JSON."""
    if not state_file or not str(state_file).strip():
        return False, None, "missing_state_file_arg"
    resolved = os.path.abspath(os.path.expanduser(str(state_file).strip()))
    if not os.path.isfile(resolved):
        return False, None, f"state_file_not_found:{resolved}"
    try:
        with open(resolved, "r", encoding="utf-8") as fh:
            data = json.load(fh)
    except (OSError, ValueError, TypeError) as exc:
        return False, None, f"corrupted_master_state:{exc}"
    if not isinstance(data, dict):
        return False, None, "corrupted_master_state:expected_json_object"
    return True, data, "ok"


def verify_idle_boundary(
    *,
    repo_root: str = ".",
    state_file: Optional[str] = None,
    require_state_file: bool = True,
    runner: Optional[Callable[..., Any]] = None,
) -> Tuple[bool, Dict[str, Any], List[str]]:
    """
    Verify safe Schichtwechsel IDLE boundary:
    1. Zero unmerged `sprint/*` branches exist in `repo_root`.
    2. When `state_file` is supplied or `require_state_file` is True,
       `schicht_master_state.json` must parse cleanly and report `state == "IDLE"`.
    """
    reasons: List[str] = []
    git_ok, branches, git_err = list_active_sprint_branches(repo_root=repo_root, runner=runner)
    if not git_ok:
        reasons.append(git_err or "git_branch_check_failed")
    elif branches:
        reasons.append(f"active_sprint_branches:{','.join(branches)}")

    state_data: Dict[str, Any] = {}
    if state_file is not None or require_state_file:
        st_ok, parsed, st_err = read_master_state(state_file)
        if not st_ok or parsed is None:
            reasons.append(st_err)
        else:
            state_data = parsed
            current_state = str(parsed.get("state") or "").strip().upper()
            if current_state != "IDLE":
                reasons.append(f"master_state_not_idle:{current_state or 'UNSET'}")

    return len(reasons) == 0, state_data, reasons


def is_external_helper_installed(
    *,
    cache_dir: str = DEFAULT_CACHE_DIR,
    helper_marker: Optional[str] = None,
    systemd_unit: str = DEFAULT_SYSTEMD_UNIT,
    runner: Optional[Callable[..., Any]] = None,
) -> Tuple[bool, str]:
    """Detect whether the companion external host restart helper is installed."""
    marker_path = os.path.abspath(
        os.path.expanduser(helper_marker or os.path.join(cache_dir, DEFAULT_HELPER_MARKER_NAME))
    )
    if os.path.exists(marker_path):
        return True, f"marker:{marker_path}"

    run_fn = runner or subprocess.run
    try:
        res = run_fn(
            ["systemctl", "--user", "is-enabled", systemd_unit],
            capture_output=True,
            text=True,
            timeout=5,
        )
        out = (getattr(res, "stdout", "") or "").strip().lower()
        if getattr(res, "returncode", 1) == 0 and out in {
            "enabled",
            "enabled-runtime",
            "static",
            "indirect",
        }:
            return True, f"systemd:{systemd_unit}:{out}"
    except Exception:
        pass

    return False, "not_installed"


def inspect_master_transcript(
    transcript_path: Optional[str] = None,
    *,
    master_conversation_id: Optional[str] = None,
    brain_root: str = DEFAULT_BRAIN_ROOT,
    max_steps: int = DEFAULT_MAX_TRANSCRIPT_STEPS,
    weekly_rollover: bool = False,
) -> Dict[str, Any]:
    """
    Inspect Master Orchestrator transcript.jsonl step count & size and emit
    a rotation / /compact advisory when > max_steps or on weekly rollover.
    """
    resolved_path: Optional[str] = None
    if transcript_path:
        resolved_path = os.path.abspath(os.path.expanduser(transcript_path))
    elif master_conversation_id:
        resolved_path = os.path.join(
            os.path.abspath(os.path.expanduser(brain_root)),
            master_conversation_id.strip(),
            ".system_generated",
            "logs",
            "transcript.jsonl",
        )

    exists = bool(resolved_path and os.path.isfile(resolved_path))
    steps = 0
    size_bytes = 0
    if exists and resolved_path is not None:
        try:
            size_bytes = os.path.getsize(resolved_path)
            with open(resolved_path, "r", encoding="utf-8", errors="replace") as fh:
                steps = sum(1 for line in fh if line.strip())
        except OSError:
            exists = False
            steps = 0
            size_bytes = 0

    reasons: List[str] = []
    if steps > max_steps:
        reasons.append(f"steps={steps} > {max_steps}")
    if weekly_rollover:
        reasons.append("weekly_rollover")
    advisory = bool(reasons)
    advisory_msg = (
        f"Master transcript rotation advisory ({', '.join(reasons)}): "
        f"rotate to a fresh Master Orchestrator conversation or run /compact "
        f"(size={round(size_bytes / (1024 * 1024), 3)} MiB)."
        if advisory
        else None
    )

    return {
        "transcript_path": resolved_path,
        "transcript_exists": exists,
        "transcript_steps": steps,
        "transcript_bytes": size_bytes,
        "transcript_mib": round(size_bytes / (1024 * 1024), 3),
        "max_steps": max_steps,
        "weekly_rollover": weekly_rollover,
        "rotation_advisory": advisory,
        "rotation_advisory_message": advisory_msg,
    }


def atomic_write_json(path: str, payload: Dict[str, Any]) -> None:
    """Atomically write JSON payload to `path` via temp file + fsync + os.replace."""
    target = os.path.abspath(os.path.expanduser(path))
    parent = os.path.dirname(target)
    if parent:
        os.makedirs(parent, exist_ok=True)
    tmp_path: Optional[str] = None
    try:
        with tempfile.NamedTemporaryFile(
            mode="w",
            encoding="utf-8",
            dir=parent or ".",
            prefix=".tmp_hygiene_",
            suffix=".json",
            delete=False,
        ) as fh:
            tmp_path = fh.name
            json.dump(payload, fh, indent=2, sort_keys=True)
            fh.write("\n")
            fh.flush()
            os.fsync(fh.fileno())
        os.replace(tmp_path, target)
        tmp_path = None
    finally:
        if tmp_path and os.path.exists(tmp_path):
            try:
                os.unlink(tmp_path)
            except OSError:
                pass


def evaluate_host_memory_hygiene(
    *,
    threshold_mib: float = DEFAULT_THRESHOLD_MIB,
    proc_root: str = "/proc",
    process_name: str = DEFAULT_PROCESS_NAME,
    repo_root: str = ".",
    state_file: Optional[str] = None,
    cache_dir: str = DEFAULT_CACHE_DIR,
    helper_marker: Optional[str] = None,
    systemd_unit: str = DEFAULT_SYSTEMD_UNIT,
    helper_installed_override: Optional[bool] = None,
    master_id: Optional[str] = None,
    transcript_path: Optional[str] = None,
    brain_root: str = DEFAULT_BRAIN_ROOT,
    max_steps: int = DEFAULT_MAX_TRANSCRIPT_STEPS,
    weekly_rollover: bool = False,
    require_idle: bool = False,
    force_trigger: bool = False,
    runner: Optional[Callable[..., Any]] = None,
    now: Optional[dt.datetime] = None,
) -> Tuple[int, Dict[str, Any]]:
    """Evaluate language_server memory, IDLE boundary safety, and Master telemetry."""
    if threshold_mib <= 0:
        raise ValueError(f"threshold_mib must be > 0 (got {threshold_mib})")
    if max_steps < 1:
        raise ValueError(f"max_steps must be >= 1 (got {max_steps})")

    resolved_cache_dir = os.path.abspath(os.path.expanduser(cache_dir))
    trigger_path = os.path.join(resolved_cache_dir, DEFAULT_TRIGGER_FILENAME)

    mem_stats = read_process_memory_mib(proc_root=proc_root, process_name=process_name)
    mem_avail_mib = read_host_mem_available_mib(proc_root=proc_root)
    exceeded = bool(mem_stats["total_mib"] >= threshold_mib)
    needs_boundary_gate = bool(exceeded or force_trigger or require_idle or state_file is not None)

    idle_ok = True
    idle_reasons: List[str] = []
    state_data: Dict[str, Any] = {}
    if needs_boundary_gate:
        idle_ok, state_data, idle_reasons = verify_idle_boundary(
            repo_root=repo_root,
            state_file=state_file,
            require_state_file=bool(exceeded or force_trigger or require_idle),
            runner=runner,
        )

    effective_master_id = (
        (master_id or "").strip()
        or str(state_data.get("master_conversation_id") or "").strip()
        or os.environ.get("ANTIGRAVITY_CONVERSATION_ID", "").strip()
        or None
    )
    transcript = inspect_master_transcript(
        transcript_path=transcript_path,
        master_conversation_id=effective_master_id,
        brain_root=brain_root,
        max_steps=max_steps,
        weekly_rollover=weekly_rollover,
    )

    result: Dict[str, Any] = {
        "status": "ok",
        "action": "proceed",
        "threshold_mib": float(threshold_mib),
        "exceeded": exceeded,
        "language_server": mem_stats,
        "host_available_mib": mem_avail_mib,
        "idle_boundary_checked": needs_boundary_gate,
        "idle_boundary_ok": idle_ok,
        "idle_refusal_reasons": idle_reasons,
        "helper_installed": False,
        "helper_source": "not_checked",
        "trigger_written": False,
        "trigger_path": trigger_path,
        "trigger_payload": None,
        "po_alert": None,
        "transcript": transcript,
    }

    if needs_boundary_gate and not idle_ok:
        result["status"] = "refused"
        result["action"] = "refused_not_idle"
        return EXIT_REFUSED_NOT_IDLE, result

    if not exceeded and not force_trigger:
        return EXIT_OK, result

    # Threshold exceeded (or force_trigger) at a verified IDLE boundary
    if helper_installed_override is not None:
        helper_ok = bool(helper_installed_override)
        helper_src = "override:installed" if helper_ok else "override:not_installed"
    else:
        helper_ok, helper_src = is_external_helper_installed(
            cache_dir=resolved_cache_dir,
            helper_marker=helper_marker,
            systemd_unit=systemd_unit,
            runner=runner,
        )
    result["helper_installed"] = helper_ok
    result["helper_source"] = helper_src

    now_utc = (now or dt.datetime.now(dt.timezone.utc)).astimezone(dt.timezone.utc)
    develop_sha = get_develop_short_sha(repo_root=repo_root, runner=runner)

    if helper_ok:
        payload: Dict[str, Any] = {
            "requested_at": now_utc.isoformat(),
            "reason": (
                f"{process_name} memory {mem_stats['total_mib']:.2f} MiB "
                f"(rss={mem_stats['rss_mib']:.2f} MiB, swap={mem_stats['swap_mib']:.2f} MiB) "
                f">= threshold {threshold_mib:.2f} MiB at IDLE boundary"
            ),
            "language_server_mib": mem_stats["total_mib"],
            "language_server_rss_mib": mem_stats["rss_mib"],
            "language_server_swap_mib": mem_stats["swap_mib"],
            "language_server_pids": mem_stats["pids"],
            "host_available_mib": mem_avail_mib,
            "threshold_mib": float(threshold_mib),
            "develop_sha": develop_sha,
            "master_conversation_id": effective_master_id,
        }
        atomic_write_json(trigger_path, payload)
        result["status"] = "restart_requested"
        result["action"] = "restart_requested"
        result["trigger_written"] = True
        result["trigger_payload"] = payload
        return EXIT_RESTART_REQUESTED, result

    alert = (
        f"PO ACTION REQUIRED (Master paused in IDLE, next Schicht NOT spawned): "
        f"{process_name} memory {mem_stats['total_mib']:.2f} MiB "
        f"(VmRSS={mem_stats['rss_mib']:.2f} MiB, VmSwap={mem_stats['swap_mib']:.2f} MiB, "
        f"host MemAvailable={mem_avail_mib if mem_avail_mib is not None else 'N/A'} MiB) "
        f">= {threshold_mib:.2f} MiB threshold, and no external host restart helper is installed. "
        f"Please restart Antigravity manually to reclaim memory before resuming."
    )
    result["status"] = "pause_manual_restart"
    result["action"] = "pause_manual_restart"
    result["po_alert"] = alert
    return EXIT_PAUSE_MANUAL_RESTART, result


def _build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Schichtwechsel language_server RSS/Swap boundary guard & Master transcript telemetry."
    )
    parser.add_argument(
        "--threshold-mib",
        type=float,
        default=DEFAULT_THRESHOLD_MIB,
        help=f"language_server VmRSS+VmSwap threshold in MiB (must be > 0, default: {int(DEFAULT_THRESHOLD_MIB)}).",
    )
    parser.add_argument("--proc-root", default="/proc", help="Procfs root directory (default: /proc).")
    parser.add_argument(
        "--process-name",
        default=DEFAULT_PROCESS_NAME,
        help=f"Target process name to sum across matching PIDs (default: {DEFAULT_PROCESS_NAME}).",
    )
    parser.add_argument("--repo-root", default=".", help="Git repository root for sprint/* branch check (default: .).")
    parser.add_argument("--state-file", default=None, help="Path to schicht_master_state.json.")
    parser.add_argument("--cache-dir", default=DEFAULT_CACHE_DIR, help=f"Hygiene cache dir (default: {DEFAULT_CACHE_DIR}).")
    parser.add_argument("--helper-marker", default=None, help="Optional path to helper_installed marker file.")
    parser.add_argument("--systemd-unit", default=DEFAULT_SYSTEMD_UNIT, help=f"Systemd user unit name (default: {DEFAULT_SYSTEMD_UNIT}).")
    parser.add_argument("--master-id", default=None, help="Master Orchestrator conversation ID.")
    parser.add_argument("--transcript-path", default=None, help="Explicit path to Master transcript.jsonl.")
    parser.add_argument("--brain-root", default=DEFAULT_BRAIN_ROOT, help=f"Antigravity brain root (default: {DEFAULT_BRAIN_ROOT}).")
    parser.add_argument("--max-steps", type=int, default=DEFAULT_MAX_TRANSCRIPT_STEPS, help=f"Master transcript step advisory threshold (default: {DEFAULT_MAX_TRANSCRIPT_STEPS}).")
    parser.add_argument("--weekly-rollover", action="store_true", help="Emit Master transcript rotation advisory for weekly rollover.")
    parser.add_argument("--require-idle", action="store_true", help="Fail non-zero unless verified IDLE boundary even when below memory threshold.")
    parser.add_argument("--force-trigger", action="store_true", help="Force threshold-exceeded boundary action (testing/manual drill; still enforces IDLE gate).")
    parser.add_argument("--json", action="store_true", help="Print structured JSON result.")
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = _build_parser().parse_args(argv)
    if args.threshold_mib <= 0:
        print(f"Error: --threshold-mib must be > 0 (got {args.threshold_mib}).", file=sys.stderr)
        return EXIT_INVALID_ARGS
    if args.max_steps < 1:
        print(f"Error: --max-steps must be >= 1 (got {args.max_steps}).", file=sys.stderr)
        return EXIT_INVALID_ARGS

    rc, result = evaluate_host_memory_hygiene(
        threshold_mib=args.threshold_mib,
        proc_root=args.proc_root,
        process_name=args.process_name,
        repo_root=args.repo_root,
        state_file=args.state_file,
        cache_dir=args.cache_dir,
        helper_marker=args.helper_marker,
        systemd_unit=args.systemd_unit,
        master_id=args.master_id,
        transcript_path=args.transcript_path,
        brain_root=args.brain_root,
        max_steps=args.max_steps,
        weekly_rollover=args.weekly_rollover,
        require_idle=args.require_idle,
        force_trigger=args.force_trigger,
    )

    if args.json:
        print(json.dumps(result, indent=2, sort_keys=True))
    else:
        ls = result["language_server"]
        avail = result["host_available_mib"]
        avail_str = f"{avail:.2f} MiB" if avail is not None else "N/A"
        print(
            f"[host-memory-hygiene] action={result['action']} "
            f"process={ls['process_name']} pids={ls['pids']} "
            f"rss={ls['rss_mib']:.2f} MiB swap={ls['swap_mib']:.2f} MiB "
            f"total={ls['total_mib']:.2f} MiB threshold={result['threshold_mib']:.2f} MiB "
            f"host_available={avail_str}"
        )
        tr = result["transcript"]
        if tr.get("transcript_exists"):
            print(
                f"[host-memory-hygiene] master_transcript steps={tr['transcript_steps']} "
                f"size={tr['transcript_mib']:.3f} MiB"
            )
        if tr.get("rotation_advisory_message"):
            print(f"[host-memory-hygiene] ADVISORY: {tr['rotation_advisory_message']}", file=sys.stderr)
        if result["action"] == "refused_not_idle":
            print(
                f"[host-memory-hygiene] REFUSED: IDLE boundary check failed ({', '.join(result['idle_refusal_reasons'])}). "
                "No restart trigger written.",
                file=sys.stderr,
            )
        elif result["action"] == "restart_requested":
            print(f"[host-memory-hygiene] Wrote atomic restart trigger: {result['trigger_path']}")
        elif result["action"] == "pause_manual_restart" and result.get("po_alert"):
            print(f"[host-memory-hygiene] {result['po_alert']}", file=sys.stderr)

    return rc


if __name__ == "__main__":
    sys.exit(main())
