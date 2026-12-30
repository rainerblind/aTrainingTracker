#!/usr/bin/env python3
"""Offline unit tests for tools/host_memory_hygiene.py (ATT-10241 / TST-PRO-150)."""

from __future__ import annotations

import ast
import datetime as dt
import io
import json
import os
import re
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import MagicMock, patch

TOOLS_DIR = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.abspath(os.path.join(TOOLS_DIR, ".."))
if TOOLS_DIR not in sys.path:
    sys.path.insert(0, TOOLS_DIR)

import host_memory_hygiene as hygiene  # noqa: E402
from verify_requirement_governance import tst  # noqa: E402


def _init_git_repo(repo_dir: str, *, with_sprint_branch: bool = False) -> None:
    subprocess.run(["git", "init", "-b", "develop", repo_dir], check=True, capture_output=True)
    subprocess.run(["git", "config", "user.name", "Tester"], cwd=repo_dir, check=True)
    subprocess.run(["git", "config", "user.email", "tester@example.com"], cwd=repo_dir, check=True)
    with open(os.path.join(repo_dir, "README.md"), "w", encoding="utf-8") as fh:
        fh.write("init\n")
    subprocess.run(["git", "add", "README.md"], cwd=repo_dir, check=True)
    subprocess.run(["git", "commit", "-m", "init"], cwd=repo_dir, check=True, capture_output=True)
    if with_sprint_branch:
        subprocess.run(["git", "checkout", "-b", "sprint/2026-12-07_01_Früh"], cwd=repo_dir, check=True, capture_output=True)
        subprocess.run(["git", "checkout", "develop"], cwd=repo_dir, check=True, capture_output=True)


def _create_fake_proc(proc_dir: str, processes: list[dict], mem_available_kib: int | None = 8388608) -> None:
    os.makedirs(proc_dir, exist_ok=True)
    if mem_available_kib is not None:
        with open(os.path.join(proc_dir, "meminfo"), "w", encoding="utf-8") as fh:
            fh.write(f"MemTotal:       31457280 kB\nMemAvailable:   {mem_available_kib} kB\n")
    for p in processes:
        pid_dir = os.path.join(proc_dir, str(p["pid"]))
        os.makedirs(pid_dir, exist_ok=True)
        if "comm" in p:
            with open(os.path.join(pid_dir, "comm"), "w", encoding="utf-8") as fh:
                fh.write(p["comm"] + "\n")
        if "cmdline" in p:
            with open(os.path.join(pid_dir, "cmdline"), "wb") as fh:
                fh.write(p["cmdline"])
        status_lines = [f"Name:\t{p.get('comm', 'proc')}\n", f"VmRSS:\t{p['rss_kib']} kB\n"]
        if "swap_kib" in p and p["swap_kib"] is not None:
            status_lines.append(f"VmSwap:\t{p['swap_kib']} kB\n")
        with open(os.path.join(pid_dir, "status"), "w", encoding="utf-8") as fh:
            fh.writelines(status_lines)


def _parse_governance_version(gov_text: str) -> tuple[int, int, int]:
    """Parse the **Version**: X.Y.Z semver header from aspice_governance.md."""
    ver_match = re.search(r"^\*\*Version\*\*:\s*(\d+)\.(\d+)\.(\d+)\b", gov_text, re.MULTILINE)
    if ver_match is None:
        raise ValueError("Missing **Version**: X.Y.Z header in aspice_governance.md")
    return tuple(int(part) for part in ver_match.groups())


def _write_state(path: str, payload: object) -> None:
    with open(path, "w", encoding="utf-8") as fh:
        if isinstance(payload, str):
            fh.write(payload)
        else:
            json.dump(payload, fh)


class TestHostMemoryHygiene(unittest.TestCase):
    @tst("TST-PRO-150.2")
    def test_read_process_memory_multi_pid_sum_zero_swap_and_missing_proc(self):
        with tempfile.TemporaryDirectory() as tmp:
            proc_dir = os.path.join(tmp, "proc")
            _create_fake_proc(
                proc_dir,
                [
                    {"pid": 1001, "comm": "language_server", "rss_kib": 2048 * 1024, "swap_kib": 512 * 1024},
                    {"pid": 1002, "comm": "other_name", "cmdline": b"/opt/antigravity/language_server\x00--standalone\x00", "rss_kib": 1024 * 1024, "swap_kib": None},
                    {"pid": 1003, "comm": "python3", "cmdline": b"/usr/bin/python3\x00script.py\x00", "rss_kib": 999999, "swap_kib": 999999},
                ],
                mem_available_kib=12288 * 1024,
            )
            stats = hygiene.read_process_memory_mib(proc_root=proc_dir)
            self.assertTrue(stats["proc_available"])
            self.assertEqual([1001, 1002], stats["pids"])
            self.assertAlmostEqual(3072.0, stats["rss_mib"], places=2)
            self.assertAlmostEqual(512.0, stats["swap_mib"], places=2)
            self.assertAlmostEqual(3584.0, stats["total_mib"], places=2)
            self.assertAlmostEqual(12288.0, hygiene.read_host_mem_available_mib(proc_root=proc_dir), places=2)

            missing = hygiene.read_process_memory_mib(proc_root=os.path.join(tmp, "no_proc"))
            self.assertFalse(missing["proc_available"])
            self.assertEqual([], missing["pids"])
            self.assertEqual(0.0, missing["total_mib"])
            self.assertIsNone(hygiene.read_host_mem_available_mib(proc_root=os.path.join(tmp, "no_proc")))

    @tst("TST-PRO-150.2")
    def test_invalid_threshold_rejected(self):
        for bad in ("0", "-512"):
            stderr = io.StringIO()
            with patch("sys.stderr", stderr):
                rc = hygiene.main(["--threshold-mib", bad])
            self.assertEqual(hygiene.EXIT_INVALID_ARGS, rc)
        with self.assertRaises(ValueError):
            hygiene.evaluate_host_memory_hygiene(threshold_mib=0)

    @tst("TST-PRO-150.2")
    def test_ac2_below_threshold_exits_zero_and_writes_no_trigger(self):
        with tempfile.TemporaryDirectory() as tmp:
            repo_dir = os.path.join(tmp, "repo")
            _init_git_repo(repo_dir, with_sprint_branch=False)
            proc_dir = os.path.join(tmp, "proc")
            _create_fake_proc(
                proc_dir,
                [{"pid": 2001, "comm": "language_server", "rss_kib": 1500 * 1024, "swap_kib": 0}],
                mem_available_kib=16384 * 1024,
            )
            state_path = os.path.join(tmp, "schicht_master_state.json")
            _write_state(state_path, {"state": "IDLE", "master_conversation_id": "master-1"})
            cache_dir = os.path.join(tmp, "cache")

            stdout = io.StringIO()
            with patch("sys.stdout", stdout):
                rc = hygiene.main(
                    [
                        "--proc-root", proc_dir,
                        "--repo-root", repo_dir,
                        "--state-file", state_path,
                        "--cache-dir", cache_dir,
                        "--json",
                    ]
                )
            self.assertEqual(hygiene.EXIT_OK, rc)
            payload = json.loads(stdout.getvalue())
            self.assertEqual("proceed", payload["action"])
            self.assertFalse(payload["exceeded"])
            self.assertFalse(payload["trigger_written"])
            self.assertFalse(os.path.exists(os.path.join(cache_dir, "restart_requested.json")))

    @tst("TST-PRO-150.2")
    def test_ac3_above_threshold_with_helper_marker_or_systemd_writes_atomic_trigger(self):
        with tempfile.TemporaryDirectory() as tmp:
            repo_dir = os.path.join(tmp, "repo")
            _init_git_repo(repo_dir, with_sprint_branch=False)
            proc_dir = os.path.join(tmp, "proc")
            _create_fake_proc(
                proc_dir,
                [{"pid": 3001, "comm": "language_server", "rss_kib": 3500 * 1024, "swap_kib": 1000 * 1024}],
                mem_available_kib=4096 * 1024,
            )
            state_path = os.path.join(tmp, "schicht_master_state.json")
            _write_state(state_path, {"state": "IDLE", "master_conversation_id": "master-conv-42"})
            cache_dir = os.path.join(tmp, "cache")
            os.makedirs(cache_dir, exist_ok=True)
            marker = os.path.join(cache_dir, "helper_installed")
            with open(marker, "w", encoding="utf-8") as fh:
                fh.write("1\n")

            fixed_now = dt.datetime(2026, 12, 7, 6, 0, 0, tzinfo=dt.timezone.utc)
            rc, result = hygiene.evaluate_host_memory_hygiene(
                proc_root=proc_dir,
                repo_root=repo_dir,
                state_file=state_path,
                cache_dir=cache_dir,
                now=fixed_now,
            )
            self.assertEqual(hygiene.EXIT_RESTART_REQUESTED, rc)
            self.assertEqual("restart_requested", result["action"])
            self.assertTrue(result["trigger_written"])
            trigger_file = os.path.join(cache_dir, "restart_requested.json")
            self.assertTrue(os.path.isfile(trigger_file))
            with open(trigger_file, "r", encoding="utf-8") as fh:
                trig = json.load(fh)
            self.assertEqual("2026-12-07T06:00:00+00:00", trig["requested_at"])
            self.assertAlmostEqual(4500.0, trig["language_server_mib"], places=2)
            self.assertAlmostEqual(4096.0, trig["host_available_mib"], places=2)
            self.assertEqual("master-conv-42", trig["master_conversation_id"])
            self.assertTrue(bool(trig["develop_sha"]))
            self.assertIn("4500.00 MiB", trig["reason"])

            # Also verify systemd is-enabled detection when marker absent
            os.unlink(marker)
            os.unlink(trigger_file)

            def fake_runner(cmd, **kwargs):
                if cmd[:3] == ["systemctl", "--user", "is-enabled"]:
                    m = MagicMock()
                    m.returncode = 0
                    m.stdout = "enabled\n"
                    m.stderr = ""
                    return m
                return subprocess.run(cmd, **kwargs)

            rc2, result2 = hygiene.evaluate_host_memory_hygiene(
                proc_root=proc_dir,
                repo_root=repo_dir,
                state_file=state_path,
                cache_dir=cache_dir,
                runner=fake_runner,
            )
            self.assertEqual(hygiene.EXIT_RESTART_REQUESTED, rc2)
            self.assertTrue(result2["helper_installed"])
            self.assertTrue(result2["helper_source"].startswith("systemd:"))
            self.assertTrue(os.path.isfile(trigger_file))

    @tst("TST-PRO-150.2")
    def test_ac1_ac2_above_threshold_without_helper_notifies_jira_dedup_and_exits_zero(self):
        with tempfile.TemporaryDirectory() as tmp:
            repo_dir = os.path.join(tmp, "repo")
            _init_git_repo(repo_dir, with_sprint_branch=False)
            proc_dir = os.path.join(tmp, "proc")
            _create_fake_proc(
                proc_dir,
                [{"pid": 4001, "comm": "language_server", "rss_kib": 4000 * 1024, "swap_kib": 500 * 1024}],
                mem_available_kib=2048 * 1024,
            )
            state_path = os.path.join(tmp, "schicht_master_state.json")
            _write_state(state_path, {"state": "IDLE", "master_conversation_id": "master-99"})
            cache_dir = os.path.join(tmp, "cache")
            fake_cli = os.path.join(tmp, "fake_jira_util.py")
            with open(fake_cli, "w", encoding="utf-8") as fh:
                fh.write("# stub\n")

            recorded_cmds: list[list[str]] = []

            def create_flow_runner(cmd, **kwargs):
                recorded_cmds.append(list(cmd))
                if cmd[:3] == ["systemctl", "--user", "is-enabled"]:
                    raise FileNotFoundError("systemctl not found")
                if len(cmd) >= 5 and cmd[1] == fake_cli:
                    subcmd = cmd[4]
                    m = MagicMock()
                    m.returncode = 0
                    m.stderr = ""
                    if subcmd == "search":
                        m.stdout = ""
                    elif subcmd == "create-issue":
                        m.stdout = "Issue ATT-10901 created.\nRanked ATT-10901 at the top of the backlog.\n"
                    elif subcmd == "assign":
                        m.stdout = "Assigned ATT-10901 to human.\n"
                    else:
                        m.stdout = ""
                    return m
                return subprocess.run(cmd, **kwargs)

            rc, result = hygiene.evaluate_host_memory_hygiene(
                proc_root=proc_dir,
                repo_root=repo_dir,
                state_file=state_path,
                cache_dir=cache_dir,
                jira_util_path=fake_cli,
                runner=create_flow_runner,
            )
            self.assertEqual(hygiene.EXIT_OK, rc)
            self.assertEqual("notify_continue", result["action"])
            self.assertFalse(result["trigger_written"])
            self.assertFalse(os.path.exists(os.path.join(cache_dir, "restart_requested.json")))
            self.assertIn("VmRSS=4000.00 MiB", result["po_alert"])
            self.assertIn("VmSwap=500.00 MiB", result["po_alert"])

            jira_cmds = [c for c in recorded_cmds if len(c) >= 5 and c[1] == fake_cli]
            self.assertEqual(["search", "create-issue", "assign"], [c[4] for c in jira_cmds])
            search_cmd, create_cmd, assign_cmd = jira_cmds
            self.assertIn("host-memory-hygiene-alert", search_cmd[5])
            self.assertIn("status != \"Erledigt\"", search_cmd[5])
            self.assertNotIn("--add-to-sprint", create_cmd)
            self.assertIn("--top", create_cmd)
            self.assertIn("--parent=ATT-232", create_cmd)
            self.assertIn("--type=Verbesserung", create_cmd)
            self.assertIn("--labels=human-execution,host-memory-hygiene-alert,tier-c", create_cmd)
            self.assertIn("--tier=tier-c", create_cmd)
            self.assertEqual(["assign", "ATT-10901", "human"], assign_cmd[4:])

            note = result["jira_notifications"][0]
            self.assertEqual("created", note["status"])
            self.assertEqual("ATT-10901", note["issue_key"])
            self.assertTrue(note["created"])
            self.assertTrue(note["ranked_top"])
            self.assertFalse(note["add_to_sprint"])
            self.assertEqual("human", note["assigned_to"])

            # Second run with open ticket existing -> comment + rank-top only, zero second ticket
            recorded_cmds.clear()

            def update_flow_runner(cmd, **kwargs):
                recorded_cmds.append(list(cmd))
                if cmd[:3] == ["systemctl", "--user", "is-enabled"]:
                    raise FileNotFoundError("systemctl not found")
                if len(cmd) >= 5 and cmd[1] == fake_cli:
                    subcmd = cmd[4]
                    m = MagicMock()
                    m.returncode = 0
                    m.stderr = ""
                    if subcmd == "search":
                        m.stdout = "ATT-10901: [Verbesserung] Restart Antigravity [Zu erledigen]\n"
                    else:
                        m.stdout = "ok\n"
                    return m
                return subprocess.run(cmd, **kwargs)

            rc2, result2 = hygiene.evaluate_host_memory_hygiene(
                proc_root=proc_dir,
                repo_root=repo_dir,
                state_file=state_path,
                cache_dir=cache_dir,
                jira_util_path=fake_cli,
                runner=update_flow_runner,
            )
            self.assertEqual(hygiene.EXIT_OK, rc2)
            self.assertEqual("notify_continue", result2["action"])
            jira_cmds2 = [c for c in recorded_cmds if len(c) >= 5 and c[1] == fake_cli]
            self.assertEqual(["search", "comment", "rank-top"], [c[4] for c in jira_cmds2])
            self.assertEqual("ATT-10901", jira_cmds2[1][5])
            self.assertIn("VmRSS=`4000.00 MiB`", jira_cmds2[1][6])
            self.assertEqual(["rank-top", "ATT-10901"], jira_cmds2[2][4:])
            note2 = result2["jira_notifications"][0]
            self.assertEqual("updated", note2["status"])
            self.assertFalse(note2["created"])
            self.assertTrue(note2["updated"])
            self.assertTrue(note2["ranked_top"])

    @tst("TST-PRO-150.2")
    def test_ac4_jira_fail_open_and_no_jira_dry_run_flags(self):
        with tempfile.TemporaryDirectory() as tmp:
            repo_dir = os.path.join(tmp, "repo")
            _init_git_repo(repo_dir, with_sprint_branch=False)
            proc_dir = os.path.join(tmp, "proc")
            _create_fake_proc(
                proc_dir,
                [{"pid": 4101, "comm": "language_server", "rss_kib": 4500 * 1024, "swap_kib": 0}],
                mem_available_kib=2048 * 1024,
            )
            state_path = os.path.join(tmp, "schicht_master_state.json")
            _write_state(state_path, {"state": "IDLE", "master_conversation_id": "master-failopen"})
            cache_dir = os.path.join(tmp, "cache")
            fake_cli = os.path.join(tmp, "fake_jira_util.py")
            with open(fake_cli, "w", encoding="utf-8") as fh:
                fh.write("# stub\n")

            def failing_jira_runner(cmd, **kwargs):
                if cmd[:3] == ["systemctl", "--user", "is-enabled"]:
                    raise FileNotFoundError("systemctl not found")
                if len(cmd) >= 5 and cmd[1] == fake_cli:
                    m = MagicMock()
                    m.returncode = 1
                    m.stdout = ""
                    m.stderr = "Connection timed out to Jira Cloud"
                    return m
                return subprocess.run(cmd, **kwargs)

            stderr = io.StringIO()
            with patch("sys.stderr", stderr):
                rc, result = hygiene.evaluate_host_memory_hygiene(
                    proc_root=proc_dir,
                    repo_root=repo_dir,
                    state_file=state_path,
                    cache_dir=cache_dir,
                    jira_util_path=fake_cli,
                    runner=failing_jira_runner,
                )
            self.assertEqual(hygiene.EXIT_OK, rc)
            self.assertEqual("notify_continue", result["action"])
            self.assertEqual("error_fail_open", result["jira_notifications"][0]["status"])
            self.assertTrue(result["jira_errors"])
            self.assertIn("WARNING: fail-open Jira notification error", stderr.getvalue())

            # --no-jira and --dry-run must execute zero Jira CLI calls
            called_jira = []

            def spy_runner(cmd, **kwargs):
                if cmd[:3] == ["systemctl", "--user", "is-enabled"]:
                    raise FileNotFoundError("systemctl not found")
                if len(cmd) >= 5 and cmd[1] == fake_cli:
                    called_jira.append(cmd)
                return subprocess.run(cmd, **kwargs)

            for flag in ("--no-jira", "--dry-run"):
                stdout = io.StringIO()
                with patch("sys.stdout", stdout):
                    rc_flag = hygiene.main(
                        [
                            "--proc-root", proc_dir,
                            "--repo-root", repo_dir,
                            "--state-file", state_path,
                            "--cache-dir", cache_dir,
                            "--jira-util", fake_cli,
                            flag,
                            "--json",
                        ]
                    )
                self.assertEqual(hygiene.EXIT_OK, rc_flag)
                payload = json.loads(stdout.getvalue())
                self.assertEqual("notify_continue", payload["action"])
            self.assertEqual([], called_jira)

    @tst("TST-PRO-150.2")
    def test_ac5_refuses_active_sprint_branch_non_idle_and_corrupted_state(self):
        with tempfile.TemporaryDirectory() as tmp:
            proc_dir = os.path.join(tmp, "proc")
            _create_fake_proc(
                proc_dir,
                [{"pid": 5001, "comm": "language_server", "rss_kib": 5000 * 1024, "swap_kib": 0}],
            )
            cache_dir = os.path.join(tmp, "cache")
            os.makedirs(cache_dir, exist_ok=True)
            with open(os.path.join(cache_dir, "helper_installed"), "w", encoding="utf-8") as fh:
                fh.write("1\n")
            trigger_file = os.path.join(cache_dir, "restart_requested.json")

            # 1. Active sprint/* branch must refuse with non-zero and write NO trigger
            repo_active = os.path.join(tmp, "repo_active")
            _init_git_repo(repo_active, with_sprint_branch=True)
            idle_state = os.path.join(tmp, "idle.json")
            _write_state(idle_state, {"state": "IDLE"})
            rc_branch, res_branch = hygiene.evaluate_host_memory_hygiene(
                proc_root=proc_dir,
                repo_root=repo_active,
                state_file=idle_state,
                cache_dir=cache_dir,
            )
            self.assertEqual(hygiene.EXIT_REFUSED_NOT_IDLE, rc_branch)
            self.assertEqual("refused_not_idle", res_branch["action"])
            self.assertFalse(os.path.exists(trigger_file))

            # 2. Clean repo, but non-IDLE state
            repo_clean = os.path.join(tmp, "repo_clean")
            _init_git_repo(repo_clean, with_sprint_branch=False)
            running_state = os.path.join(tmp, "running.json")
            _write_state(running_state, {"state": "RUNNING"})
            rc_run, res_run = hygiene.evaluate_host_memory_hygiene(
                proc_root=proc_dir,
                repo_root=repo_clean,
                state_file=running_state,
                cache_dir=cache_dir,
            )
            self.assertEqual(hygiene.EXIT_REFUSED_NOT_IDLE, rc_run)
            self.assertIn("master_state_not_idle:RUNNING", res_run["idle_refusal_reasons"])
            self.assertFalse(os.path.exists(trigger_file))

            # 3. Corrupted state JSON
            corrupt_state = os.path.join(tmp, "corrupt.json")
            _write_state(corrupt_state, "{not valid json")
            rc_corrupt, res_corrupt = hygiene.evaluate_host_memory_hygiene(
                proc_root=proc_dir,
                repo_root=repo_clean,
                state_file=corrupt_state,
                cache_dir=cache_dir,
            )
            self.assertEqual(hygiene.EXIT_REFUSED_NOT_IDLE, rc_corrupt)
            self.assertTrue(any(r.startswith("corrupted_master_state:") for r in res_corrupt["idle_refusal_reasons"]))
            self.assertFalse(os.path.exists(trigger_file))

            # 4. Missing state file
            rc_missing, _ = hygiene.evaluate_host_memory_hygiene(
                proc_root=proc_dir,
                repo_root=repo_clean,
                state_file=None,
                cache_dir=cache_dir,
            )
            self.assertEqual(hygiene.EXIT_REFUSED_NOT_IDLE, rc_missing)
            self.assertFalse(os.path.exists(trigger_file))

    @tst("TST-PRO-150.3")
    def test_master_transcript_telemetry_and_rotation_advisory(self):
        with tempfile.TemporaryDirectory() as tmp:
            # Missing transcript handled gracefully
            missing = hygiene.inspect_master_transcript(
                master_conversation_id="missing-id",
                brain_root=tmp,
            )
            self.assertFalse(missing["transcript_exists"])
            self.assertEqual(0, missing["transcript_steps"])
            self.assertFalse(missing["rotation_advisory"])

            # <= 500 steps -> no advisory unless weekly_rollover=True
            logs_dir = os.path.join(tmp, "master-1", ".system_generated", "logs")
            os.makedirs(logs_dir, exist_ok=True)
            t_path = os.path.join(logs_dir, "transcript.jsonl")
            with open(t_path, "w", encoding="utf-8") as fh:
                for i in range(500):
                    fh.write(json.dumps({"step": i}) + "\n")

            ok_tel = hygiene.inspect_master_transcript(master_conversation_id="master-1", brain_root=tmp)
            self.assertTrue(ok_tel["transcript_exists"])
            self.assertEqual(500, ok_tel["transcript_steps"])
            self.assertGreater(ok_tel["transcript_bytes"], 0)
            self.assertFalse(ok_tel["rotation_advisory"])

            weekly_tel = hygiene.inspect_master_transcript(
                master_conversation_id="master-1",
                brain_root=tmp,
                weekly_rollover=True,
            )
            self.assertTrue(weekly_tel["rotation_advisory"])
            self.assertIn("/compact", weekly_tel["rotation_advisory_message"])

            # > 500 steps -> rotation advisory
            with open(t_path, "a", encoding="utf-8") as fh:
                fh.write(json.dumps({"step": 500}) + "\n")
            high_tel = hygiene.inspect_master_transcript(master_conversation_id="master-1", brain_root=tmp)
            self.assertEqual(501, high_tel["transcript_steps"])
            self.assertTrue(high_tel["rotation_advisory"])
            self.assertIn("steps=501 > 500", high_tel["rotation_advisory_message"])

    @tst("TST-PRO-150.3")
    def test_ac3_master_transcript_rotation_jira_dedup_and_fail_open(self):
        with tempfile.TemporaryDirectory() as tmp:
            repo_dir = os.path.join(tmp, "repo")
            _init_git_repo(repo_dir, with_sprint_branch=False)
            proc_dir = os.path.join(tmp, "proc")
            _create_fake_proc(
                proc_dir,
                [{"pid": 6001, "comm": "language_server", "rss_kib": 1000 * 1024, "swap_kib": 0}],
            )
            state_path = os.path.join(tmp, "schicht_master_state.json")
            _write_state(state_path, {"state": "IDLE", "master_conversation_id": "master-rot"})
            logs_dir = os.path.join(tmp, "master-rot", ".system_generated", "logs")
            os.makedirs(logs_dir, exist_ok=True)
            t_path = os.path.join(logs_dir, "transcript.jsonl")
            with open(t_path, "w", encoding="utf-8") as fh:
                for i in range(505):
                    fh.write(json.dumps({"step": i}) + "\n")
            fake_cli = os.path.join(tmp, "fake_jira_util.py")
            with open(fake_cli, "w", encoding="utf-8") as fh:
                fh.write("# stub\n")

            cmds: list[list[str]] = []

            def create_runner(cmd, **kwargs):
                cmds.append(list(cmd))
                if len(cmd) >= 5 and cmd[1] == fake_cli:
                    m = MagicMock()
                    m.returncode = 0
                    m.stderr = ""
                    if cmd[4] == "search":
                        m.stdout = ""
                    elif cmd[4] == "create-issue":
                        m.stdout = "Issue ATT-10902 created.\n"
                    else:
                        m.stdout = "ok\n"
                    return m
                return subprocess.run(cmd, **kwargs)

            rc, res = hygiene.evaluate_host_memory_hygiene(
                proc_root=proc_dir,
                repo_root=repo_dir,
                state_file=state_path,
                brain_root=tmp,
                jira_util_path=fake_cli,
                runner=create_runner,
            )
            self.assertEqual(hygiene.EXIT_OK, rc)
            self.assertEqual("proceed", res["action"])
            jira_cmds = [c for c in cmds if len(c) >= 5 and c[1] == fake_cli]
            self.assertEqual(["search", "create-issue", "assign"], [c[4] for c in jira_cmds])
            self.assertIn("master-transcript-rotation-alert", jira_cmds[0][5])
            self.assertIn("--labels=human-execution,master-transcript-rotation-alert,tier-c", jira_cmds[1])
            self.assertNotIn("--add-to-sprint", jira_cmds[1])
            self.assertEqual(["assign", "ATT-10902", "human"], jira_cmds[2][4:])
            self.assertEqual("created", res["jira_notifications"][0]["status"])

            # Existing open ticket -> comment + rank-top, no second ticket
            cmds.clear()

            def update_runner(cmd, **kwargs):
                cmds.append(list(cmd))
                if len(cmd) >= 5 and cmd[1] == fake_cli:
                    m = MagicMock()
                    m.returncode = 0
                    m.stderr = ""
                    m.stdout = "ATT-10902: [Verbesserung] Rotate Master [Zu erledigen]\n" if cmd[4] == "search" else "ok\n"
                    return m
                return subprocess.run(cmd, **kwargs)

            rc2, res2 = hygiene.evaluate_host_memory_hygiene(
                proc_root=proc_dir,
                repo_root=repo_dir,
                state_file=state_path,
                brain_root=tmp,
                weekly_rollover=True,
                jira_util_path=fake_cli,
                runner=update_runner,
            )
            self.assertEqual(hygiene.EXIT_OK, rc2)
            jira_cmds2 = [c for c in cmds if len(c) >= 5 and c[1] == fake_cli]
            self.assertEqual(["search", "comment", "rank-top"], [c[4] for c in jira_cmds2])
            self.assertIn("steps=`505`", jira_cmds2[1][6])
            self.assertEqual("updated", res2["jira_notifications"][0]["status"])

            # Jira outage -> fail-open warning to stderr, still exit 0
            def outage_runner(cmd, **kwargs):
                if len(cmd) >= 5 and cmd[1] == fake_cli:
                    raise subprocess.TimeoutExpired(cmd=cmd, timeout=30)
                return subprocess.run(cmd, **kwargs)

            stderr = io.StringIO()
            with patch("sys.stderr", stderr):
                rc3, res3 = hygiene.evaluate_host_memory_hygiene(
                    proc_root=proc_dir,
                    repo_root=repo_dir,
                    state_file=state_path,
                    brain_root=tmp,
                    jira_util_path=fake_cli,
                    runner=outage_runner,
                )
            self.assertEqual(hygiene.EXIT_OK, rc3)
            self.assertEqual("error_fail_open", res3["jira_notifications"][0]["status"])
            self.assertIn("WARNING: fail-open Jira notification error", stderr.getvalue())

    @tst("TST-PRO-150.2")
    def test_ac2_notify_po_jira_ticket_cli_args_parse_in_real_jira_util(self):
        """Regression test for ATT-10350 Bounce 1/5: validate emitted CLI flags against real tools/jira_util.py parser."""
        import importlib.util

        jira_util_path = os.path.join(TOOLS_DIR, "jira_util.py")
        with open(jira_util_path, "r", encoding="utf-8") as fh:
            jira_src = fh.read()
        jira_ast = ast.parse(jira_src, filename=jira_util_path)
        main_nodes = [
            node
            for node in jira_ast.body
            if isinstance(node, ast.If)
            and isinstance(node.test, ast.Compare)
            and isinstance(node.test.left, ast.Name)
            and node.test.left.id == "__name__"
        ]
        self.assertEqual(1, len(main_nodes), "Expected single __main__ block in tools/jira_util.py")
        main_code_obj = compile(ast.Module(body=main_nodes, type_ignores=[]), jira_util_path, "exec")

        captured_calls: list[tuple[str, tuple, dict]] = []
        open_tickets: list[str] = []

        def _invoke_real_jira_cli(cmd, **kwargs):
            spec = importlib.util.spec_from_file_location("jira_util_cli_test_mod", jira_util_path)
            mod = importlib.util.module_from_spec(spec)
            try:
                spec.loader.exec_module(mod)

                def fake_search(jql, role="agent1"):
                    captured_calls.append(("search", (jql,), {"role": role}))
                    for k in open_tickets:
                        print(f"{k}: [Verbesserung] Alert [Zu erledigen]")

                def fake_create(summary, description, issuetype_id="10007", parent_key=None, role="agent1", **kw):
                    captured_calls.append(("create_issue", (summary, description, issuetype_id, parent_key), {"role": role, **kw}))
                    open_tickets.append("ATT-10999")
                    print("Issue ATT-10999 created.")
                    return "ATT-10999"

                def fake_assign(issue_key, target, role="agent1"):
                    captured_calls.append(("assign_issue", (issue_key, target), {"role": role}))
                    print(f"Assigned {issue_key} to {target}.")

                def fake_comment(issue_key, text, role="agent1"):
                    captured_calls.append(("add_comment", (issue_key, text), {"role": role}))
                    print(f"Comment added to {issue_key}.")

                def fake_rank_top(issue_key, role="agent1"):
                    captured_calls.append(("rank_at_top_of_backlog", (issue_key,), {"role": role}))
                    print(f"Ranked {issue_key} at the top of the backlog.")

                mod.get_config = lambda role=None, strip_other_roles=True: {
                    "JIRA_URL": "https://example.invalid",
                    "JIRA_COORDINATOR_USER": "coord",
                    "JIRA_COORDINATOR_TOKEN": "tok",
                }
                mod.search_issues = fake_search
                mod.create_issue = fake_create
                mod.assign_issue = fake_assign
                mod.add_comment = fake_comment
                mod.rank_at_top_of_backlog = fake_rank_top

                stdout_buf = io.StringIO()
                stderr_buf = io.StringIO()
                rc = 0
                mod.__name__ = "__main__"
                with patch.object(sys, "argv", [jira_util_path] + list(cmd[2:])), patch("sys.stdout", stdout_buf), patch("sys.stderr", stderr_buf):
                    try:
                        exec(main_code_obj, mod.__dict__)
                    except SystemExit as exc:
                        rc = exc.code if isinstance(exc.code, int) else 1

                res = MagicMock()
                res.returncode = rc
                res.stdout = stdout_buf.getvalue()
                res.stderr = stderr_buf.getvalue()
                return res
            finally:
                for diag_name in ("_jira.diagnostics", "tools._jira.diagnostics"):
                    diag_mod = sys.modules.get(diag_name)
                    if diag_mod is not None and hasattr(diag_mod, "unregister_facade"):
                        diag_mod.unregister_facade(mod.__dict__)

        # 1. Create path: real jira_util.py parser must extract labels, parent, type, tier, top, and summary/desc
        note_create = hygiene.notify_po_jira_ticket(
            alert_label=hygiene.MEMORY_ALERT_LABEL,
            summary="[Hygiene] Restart Antigravity manually",
            description="Telemetry body",
            comment_body="Updated reading",
            jira_util_path=jira_util_path,
            runner=_invoke_real_jira_cli,
        )
        self.assertEqual("created", note_create["status"], note_create)
        self.assertEqual("ATT-10999", note_create["issue_key"])
        self.assertEqual("human", note_create["assigned_to"])
        self.assertEqual(["search", "create_issue", "assign_issue"], [c[0] for c in captured_calls])
        _, c_args, c_kw = captured_calls[1]
        self.assertEqual("[Hygiene] Restart Antigravity manually", c_args[0])
        self.assertEqual("Telemetry body", c_args[1])
        self.assertEqual("Verbesserung", c_args[2])
        self.assertEqual("ATT-232", c_args[3])
        self.assertEqual("human-execution,host-memory-hygiene-alert,tier-c", c_kw["labels"])
        self.assertEqual("tier-c", c_kw["tier"])
        self.assertTrue(c_kw["rank_top"])
        self.assertFalse(c_kw["add_to_sprint"])
        self.assertEqual(("ATT-10999", "human"), captured_calls[2][1])

        # 2. Update path: real jira_util.py parser must accept search -> comment -> rank-top
        captured_calls.clear()
        note_update = hygiene.notify_po_jira_ticket(
            alert_label=hygiene.MEMORY_ALERT_LABEL,
            summary="[Hygiene] Restart Antigravity manually",
            description="Telemetry body",
            comment_body="Updated reading 2",
            jira_util_path=jira_util_path,
            runner=_invoke_real_jira_cli,
        )
        self.assertEqual("updated", note_update["status"], note_update)
        self.assertEqual(["search", "add_comment", "rank_at_top_of_backlog"], [c[0] for c in captured_calls])
        self.assertEqual(("ATT-10999", "Updated reading 2"), captured_calls[1][1])
        self.assertEqual(("ATT-10999",), captured_calls[2][1])

    @tst("TST-PRO-150.5")
    def test_governance_skills_inventory_and_stdlib_only(self):
        with open(os.path.join(TOOLS_DIR, "host_memory_hygiene.py"), "r", encoding="utf-8") as fh:
            tree = ast.parse(fh.read())
        stdlib_mods = getattr(sys, "stdlib_module_names", set())
        for node in ast.walk(tree):
            if isinstance(node, ast.Import):
                for alias in node.names:
                    top = alias.name.split(".")[0]
                    self.assertIn(top, stdlib_mods, f"Non-stdlib import: {top}")
            elif isinstance(node, ast.ImportFrom) and node.module:
                top = node.module.split(".")[0]
                self.assertIn(top, stdlib_mods, f"Non-stdlib import: {top}")

        with open(os.path.join(REPO_ROOT, ".agents", "skills", "sprint-planner", "SKILL.md"), "r", encoding="utf-8") as fh:
            sp = fh.read()
        self.assertIn("./gradlew --stop", sp)
        self.assertIn("agent_emulator.py shutdown", sp)

        with open(os.path.join(REPO_ROOT, ".agents", "skills", "schicht-orchestrator", "SKILL.md"), "r", encoding="utf-8") as fh:
            so = fh.read()
        self.assertIn("host_memory_hygiene.py", so)
        self.assertIn("agent_emulator.py shutdown", so)
        self.assertIn("host-memory-hygiene-alert", so)
        self.assertIn("master-transcript-rotation-alert", so)
        self.assertIn("notify_continue", so)
        self.assertNotIn("pause_manual_restart", so)

        with open(os.path.join(REPO_ROOT, ".agents", "rules", "aspice_governance.md"), "r", encoding="utf-8") as fh:
            gov = fh.read()
        ver_tuple = _parse_governance_version(gov)
        self.assertGreaterEqual(ver_tuple, (1, 0, 41), f"Expected aspice_governance.md >= 1.0.41, got {ver_tuple}")
        self.assertGreaterEqual(ver_tuple, (1, 0, 44), f"Expected aspice_governance.md >= 1.0.44, got {ver_tuple}")
        self.assertIn("host_memory_hygiene.py", gov)
        with open(os.path.join(REPO_ROOT, "docs", "engineering", "rule_history_archive.md"), "r", encoding="utf-8") as fh:
            self.assertIn("ATT-10350", fh.read())

        with open(os.path.join(REPO_ROOT, "docs", "management", "tooling_and_doc_inventory.md"), "r", encoding="utf-8") as fh:
            inv = fh.read()
        self.assertIn("host_memory_hygiene.py", inv)
        self.assertIn("2026-12-06/07", inv)

    @tst("TST-PRO-150.5")
    def test_governance_semver_parsing_and_minimum_version_edges(self):
        """Verify numeric semver tuple comparison >= (1, 0, 41) handles future releases and rejects older/invalid headers."""
        min_version = (1, 0, 41)
        for ver_str, expected in (
            ("1.0.41", (1, 0, 41)),
            ("1.0.42", (1, 0, 42)),
            ("1.0.53", (1, 0, 53)),
            ("1.0.100", (1, 0, 100)),
            ("1.1.0", (1, 1, 0)),
            ("2.0.0", (2, 0, 0)),
        ):
            parsed = _parse_governance_version(f"# Header\n\n**Version**: {ver_str}  \n")
            self.assertEqual(expected, parsed)
            self.assertGreaterEqual(parsed, min_version)

        for old_ver_str, expected in (
            ("1.0.40", (1, 0, 40)),
            ("1.0.9", (1, 0, 9)),
            ("0.9.99", (0, 9, 99)),
        ):
            parsed = _parse_governance_version(f"# Header\n\n**Version**: {old_ver_str}  \n")
            self.assertEqual(expected, parsed)
            self.assertLess(parsed, min_version)

        with self.assertRaises(ValueError):
            _parse_governance_version("# Header without version\n")

    def test_att_10517_origin_develop_lag_threshold_warning_and_fail_open_jira_alert(self):
        """ATT-10517 AC2: Emit origin/develop lag warning + deduplicated PO alert only when ahead > 50, always exiting 0."""
        with tempfile.TemporaryDirectory() as tmp:
            bare_remote = os.path.join(tmp, "origin.git")
            repo_dir = os.path.join(tmp, "repo")
            proc_dir = os.path.join(tmp, "proc")
            state_path = os.path.join(tmp, "state.json")
            cache_dir = os.path.join(tmp, "cache")
            subprocess.run(["git", "init", "--bare", "-b", "develop", bare_remote], check=True, capture_output=True)
            _init_git_repo(repo_dir, with_sprint_branch=False)
            subprocess.run(["git", "remote", "add", "origin", bare_remote], cwd=repo_dir, check=True)
            subprocess.run(["git", "push", "-u", "origin", "develop"], cwd=repo_dir, check=True, capture_output=True)
            _create_fake_proc(
                proc_dir,
                [{"pid": 7001, "comm": "language_server", "rss_kib": 1000 * 1024, "swap_kib": 0}],
                mem_available_kib=8192 * 1024,
            )
            _write_state(state_path, {"state": "IDLE", "master_conversation_id": "master-lag"})

            # Exactly 50 commits ahead (<= 50) -> no lag warning
            for i in range(50):
                with open(os.path.join(repo_dir, f"c_{i}.txt"), "w", encoding="utf-8") as fh:
                    fh.write(f"{i}\n")
                subprocess.run(["git", "add", f"c_{i}.txt"], cwd=repo_dir, check=True)
                subprocess.run(["git", "commit", "-m", f"commit {i}"], cwd=repo_dir, check=True, capture_output=True)

            jira_calls = []
            rc_50, res_50 = hygiene.evaluate_host_memory_hygiene(
                proc_root=proc_dir,
                repo_root=repo_dir,
                state_file=state_path,
                cache_dir=cache_dir,
                jira_handler=lambda payload: jira_calls.append(payload) or {"status": "created", "issue_key": "ATT-99900"},
            )
            self.assertEqual(hygiene.EXIT_OK, rc_50)
            self.assertTrue(res_50["remote_sync"]["checked"])
            self.assertEqual(50, res_50["remote_sync"]["ahead"])
            self.assertFalse(res_50["remote_sync"]["lag_exceeded"])
            self.assertIsNone(res_50["remote_sync"]["warning"])
            self.assertEqual([], jira_calls)

            # 51st commit ahead (> 50) -> warning + fail-open Jira alert, exit 0
            with open(os.path.join(repo_dir, "c_50.txt"), "w", encoding="utf-8") as fh:
                fh.write("50\n")
            subprocess.run(["git", "add", "c_50.txt"], cwd=repo_dir, check=True)
            subprocess.run(["git", "commit", "-m", "commit 50"], cwd=repo_dir, check=True, capture_output=True)

            rc_51, res_51 = hygiene.evaluate_host_memory_hygiene(
                proc_root=proc_dir,
                repo_root=repo_dir,
                state_file=state_path,
                cache_dir=cache_dir,
                jira_handler=lambda payload: jira_calls.append(payload) or {"status": "created", "issue_key": "ATT-99901"},
            )
            self.assertEqual(hygiene.EXIT_OK, rc_51)
            self.assertEqual(51, res_51["remote_sync"]["ahead"])
            self.assertTrue(res_51["remote_sync"]["lag_exceeded"])
            self.assertIn("51 commit(s) ahead (> 50 threshold)", res_51["remote_sync"]["warning"])
            self.assertEqual(1, len(jira_calls))
            self.assertIn(hygiene.REMOTE_SYNC_ALERT_LABEL, jira_calls[0]["labels"])

            stderr_buf = io.StringIO()
            stdout_buf = io.StringIO()
            with patch("sys.stderr", stderr_buf), patch("sys.stdout", stdout_buf):
                rc_cli = hygiene.main(
                    [
                        "--proc-root", proc_dir,
                        "--repo-root", repo_dir,
                        "--state-file", state_path,
                        "--cache-dir", cache_dir,
                        "--no-jira",
                    ]
                )
            self.assertEqual(hygiene.EXIT_OK, rc_cli)
            self.assertIn("origin_develop_lag ahead=51", stdout_buf.getvalue())
            self.assertIn("origin/develop lag warning", stderr_buf.getvalue())


if __name__ == "__main__":
    unittest.main()
