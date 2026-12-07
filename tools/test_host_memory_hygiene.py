#!/usr/bin/env python3
"""Offline unit tests for tools/host_memory_hygiene.py (ATT-10241 / TST-PRO-150)."""

from __future__ import annotations

import ast
import datetime as dt
import io
import json
import os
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
    def test_ac4_above_threshold_without_helper_emits_po_alert_and_keeps_idle(self):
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

            def no_systemd_runner(cmd, **kwargs):
                if cmd[:3] == ["systemctl", "--user", "is-enabled"]:
                    raise FileNotFoundError("systemctl not found")
                return subprocess.run(cmd, **kwargs)

            rc, result = hygiene.evaluate_host_memory_hygiene(
                proc_root=proc_dir,
                repo_root=repo_dir,
                state_file=state_path,
                cache_dir=cache_dir,
                runner=no_systemd_runner,
            )
            self.assertEqual(hygiene.EXIT_PAUSE_MANUAL_RESTART, rc)
            self.assertEqual("pause_manual_restart", result["action"])
            self.assertFalse(result["trigger_written"])
            self.assertFalse(os.path.exists(os.path.join(cache_dir, "restart_requested.json")))
            self.assertIn("VmRSS=4000.00 MiB", result["po_alert"])
            self.assertIn("VmSwap=500.00 MiB", result["po_alert"])
            self.assertIn("IDLE", result["po_alert"])
            with open(state_path, "r", encoding="utf-8") as fh:
                self.assertEqual("IDLE", json.load(fh)["state"])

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

        with open(os.path.join(REPO_ROOT, ".agents", "rules", "aspice_governance.md"), "r", encoding="utf-8") as fh:
            gov = fh.read()
        self.assertIn("**Version**: 1.0.41", gov)
        self.assertIn("host_memory_hygiene.py", gov)

        with open(os.path.join(REPO_ROOT, "docs", "management", "tooling_and_doc_inventory.md"), "r", encoding="utf-8") as fh:
            inv = fh.read()
        self.assertIn("host_memory_hygiene.py", inv)
        self.assertIn("2026-12-06/07", inv)


if __name__ == "__main__":
    unittest.main()
