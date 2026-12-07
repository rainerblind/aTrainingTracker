#!/usr/bin/env python3
"""Offline unit tests for tools/host_hygiene/* (ATT-10242)."""

from __future__ import annotations

import glob
import json
import os
import re
import stat
import subprocess
import sys
import tempfile
import unittest

TOOLS_DIR = os.path.dirname(os.path.abspath(__file__))
HYGIENE_DIR = os.path.join(TOOLS_DIR, "host_hygiene")
WATCHDOG_SH = os.path.join(HYGIENE_DIR, "att-antigravity-watchdog.sh")
INSTALLER_SH = os.path.join(HYGIENE_DIR, "install_user_watchdog.sh")
SETUP_EARLYOOM_SH = os.path.join(HYGIENE_DIR, "setup_earlyoom_zram.sh")
SERVICE_FILE = os.path.join(HYGIENE_DIR, "att-antigravity-watchdog.service")
TIMER_FILE = os.path.join(HYGIENE_DIR, "att-antigravity-watchdog.timer")

if TOOLS_DIR not in sys.path:
    sys.path.insert(0, TOOLS_DIR)

import host_memory_hygiene as hygiene  # noqa: E402


def _init_git_repo(repo_dir: str, *, sprint_branch: str | None = None) -> None:
    subprocess.run(["git", "init", "-b", "develop", repo_dir], check=True, capture_output=True)
    subprocess.run(["git", "config", "user.name", "Tester"], cwd=repo_dir, check=True)
    subprocess.run(["git", "config", "user.email", "tester@example.com"], cwd=repo_dir, check=True)
    with open(os.path.join(repo_dir, "README.md"), "w", encoding="utf-8") as fh:
        fh.write("init\n")
    subprocess.run(["git", "add", "README.md"], cwd=repo_dir, check=True)
    subprocess.run(["git", "commit", "-m", "init"], cwd=repo_dir, check=True, capture_output=True)
    if sprint_branch:
        subprocess.run(["git", "checkout", "-b", sprint_branch], cwd=repo_dir, check=True, capture_output=True)
        subprocess.run(["git", "checkout", "develop"], cwd=repo_dir, check=True, capture_output=True)


def _write_json(path: str, payload: object) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as fh:
        if isinstance(payload, str):
            fh.write(payload)
        else:
            json.dump(payload, fh)


class TestHostHygieneWatchdog(unittest.TestCase):
    def _run_watchdog(
        self,
        *,
        home_dir: str,
        repo_dir: str,
        hygiene_dir: str,
        state_file: str | None = None,
        brain_root: str | None = None,
        events_log: str,
        alive: bool = True,
        dry_run: bool = False,
        crash_recovery: bool = True,
    ) -> subprocess.CompletedProcess[str]:
        env = os.environ.copy()
        env.update(
            {
                "HOME": home_dir,
                "ATT_REPO_DIR": repo_dir,
                "ATT_HYGIENE_DIR": hygiene_dir,
                "ATT_BRAIN_ROOT": brain_root or os.path.join(home_dir, ".gemini", "antigravity", "brain"),
                "ATT_STOP_CMD": f"echo stop >> '{events_log}'",
                "ATT_RESTART_CMD": f"echo restart >> '{events_log}'",
                "ATT_CHECK_ALIVE_CMD": "true" if alive else "false",
                "ATT_DRY_RUN": "1" if dry_run else "0",
                "ATT_CRASH_RECOVERY": "1" if crash_recovery else "0",
            }
        )
        if state_file is not None:
            env["ATT_MASTER_STATE_FILE"] = state_file
        else:
            env.pop("ATT_MASTER_STATE_FILE", None)

        return subprocess.run(
            ["bash", WATCHDOG_SH],
            env=env,
            capture_output=True,
            text=True,
            timeout=15,
        )

    def test_bash_syntax_all_shell_scripts(self) -> None:
        scripts = sorted(glob.glob(os.path.join(HYGIENE_DIR, "*.sh")))
        self.assertGreaterEqual(len(scripts), 3)
        for script in scripts:
            res = subprocess.run(["bash", "-n", script], capture_output=True, text=True, timeout=10)
            self.assertEqual(0, res.returncode, f"bash -n failed for {script}: {res.stderr}")

    def test_ac3_active_sprint_branch_blocks_restart(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            repo_dir = os.path.join(tmp, "repo")
            _init_git_repo(repo_dir, sprint_branch="sprint/2026-12-07_02_Spät")
            hygiene_dir = os.path.join(tmp, "hygiene")
            trigger = os.path.join(hygiene_dir, "restart_requested.json")
            state_file = os.path.join(tmp, "schicht_master_state.json")
            events_log = os.path.join(tmp, "events.log")
            _write_json(trigger, {"requested_at": "2026-12-07T21:00:00+00:00"})
            _write_json(state_file, {"state": "IDLE", "master_conversation_id": "m1"})

            res = self._run_watchdog(
                home_dir=tmp,
                repo_dir=repo_dir,
                hygiene_dir=hygiene_dir,
                state_file=state_file,
                events_log=events_log,
            )
            self.assertEqual(0, res.returncode, res.stderr)
            self.assertTrue(os.path.isfile(trigger), "restart_requested.json must remain when blocked")
            self.assertFalse(os.path.exists(events_log), "must neither stop nor restart during active sprint/*")
            self.assertIn("Active sprint/* branch(es) detected", res.stderr)

    def test_ac3_non_idle_and_missing_or_corrupt_state_blocks_restart(self) -> None:
        for label, state_payload in (
            ("RUNNING", {"state": "RUNNING"}),
            ("CLOSING", {"state": "CLOSING"}),
            ("CORRUPT", "{not-valid-json"),
            ("MISSING", None),
        ):
            with self.subTest(state=label):
                with tempfile.TemporaryDirectory() as tmp:
                    repo_dir = os.path.join(tmp, "repo")
                    _init_git_repo(repo_dir, sprint_branch=None)
                    hygiene_dir = os.path.join(tmp, "hygiene")
                    trigger = os.path.join(hygiene_dir, "restart_requested.json")
                    state_file = os.path.join(tmp, "schicht_master_state.json")
                    events_log = os.path.join(tmp, "events.log")
                    _write_json(trigger, {"requested_at": "2026-12-07T21:00:00+00:00"})
                    if state_payload is not None:
                        _write_json(state_file, state_payload)

                    res = self._run_watchdog(
                        home_dir=tmp,
                        repo_dir=repo_dir,
                        hygiene_dir=hygiene_dir,
                        state_file=state_file,
                        events_log=events_log,
                    )
                    self.assertEqual(0, res.returncode, res.stderr)
                    self.assertTrue(os.path.isfile(trigger))
                    self.assertFalse(os.path.exists(events_log))
                    self.assertIn("WARNING:", res.stderr)

    def test_ac2_clean_idle_executes_stop_removes_trigger_and_relaunches(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            repo_dir = os.path.join(tmp, "repo")
            _init_git_repo(repo_dir, sprint_branch=None)
            hygiene_dir = os.path.join(tmp, "hygiene")
            brain_root = os.path.join(tmp, "brain")
            master_id = "master-conv-123"
            state_file = os.path.join(brain_root, master_id, "scratch", "schicht_master_state.json")
            trigger = os.path.join(hygiene_dir, "restart_requested.json")
            events_log = os.path.join(tmp, "events.log")

            _write_json(state_file, {"state": "IDLE", "master_conversation_id": master_id})
            _write_json(trigger, {"requested_at": "2026-12-07T22:05:00+00:00", "master_conversation_id": master_id})

            # Dry-run first: verifies guard without mutating trigger or calling stop/restart.
            dry = self._run_watchdog(
                home_dir=tmp,
                repo_dir=repo_dir,
                hygiene_dir=hygiene_dir,
                brain_root=brain_root,
                events_log=events_log,
                dry_run=True,
            )
            self.assertEqual(0, dry.returncode, dry.stderr)
            self.assertTrue(os.path.isfile(trigger))
            self.assertFalse(os.path.exists(events_log))

            # Real run using master_conversation_id auto-discovery (no ATT_MASTER_STATE_FILE).
            res = self._run_watchdog(
                home_dir=tmp,
                repo_dir=repo_dir,
                hygiene_dir=hygiene_dir,
                brain_root=brain_root,
                events_log=events_log,
                dry_run=False,
            )
            self.assertEqual(0, res.returncode, res.stderr)
            self.assertFalse(os.path.exists(trigger), "restart_requested.json must be removed after stop")
            with open(events_log, "r", encoding="utf-8") as fh:
                lines = [ln.strip() for ln in fh.readlines() if ln.strip()]
            self.assertEqual(["stop", "restart"], lines)

    def test_ac4_manual_stop_suppresses_boundary_restart_and_crash_relaunch(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            repo_dir = os.path.join(tmp, "repo")
            _init_git_repo(repo_dir, sprint_branch=None)
            hygiene_dir = os.path.join(tmp, "hygiene")
            os.makedirs(hygiene_dir, exist_ok=True)
            state_file = os.path.join(tmp, "schicht_master_state.json")
            trigger = os.path.join(hygiene_dir, "restart_requested.json")
            manual_stop = os.path.join(hygiene_dir, "manual_stop")
            events_log = os.path.join(tmp, "events.log")

            _write_json(state_file, {"state": "IDLE"})
            _write_json(trigger, {"requested_at": "2026-12-07T22:05:00+00:00"})
            with open(manual_stop, "w", encoding="utf-8") as fh:
                fh.write("paused\n")

            # Case 1: boundary trigger pending + manual_stop
            res1 = self._run_watchdog(
                home_dir=tmp,
                repo_dir=repo_dir,
                hygiene_dir=hygiene_dir,
                state_file=state_file,
                events_log=events_log,
                alive=False,
            )
            self.assertEqual(0, res1.returncode, res1.stderr)
            self.assertTrue(os.path.isfile(trigger))
            self.assertFalse(os.path.exists(events_log))

            # Case 2: no boundary trigger, Antigravity dead + manual_stop
            os.unlink(trigger)
            res2 = self._run_watchdog(
                home_dir=tmp,
                repo_dir=repo_dir,
                hygiene_dir=hygiene_dir,
                state_file=state_file,
                events_log=events_log,
                alive=False,
            )
            self.assertEqual(0, res2.returncode, res2.stderr)
            self.assertFalse(os.path.exists(events_log))

    def test_unexpected_dead_antigravity_without_manual_stop_relaunches(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            repo_dir = os.path.join(tmp, "repo")
            _init_git_repo(repo_dir, sprint_branch=None)
            hygiene_dir = os.path.join(tmp, "hygiene")
            events_log = os.path.join(tmp, "events.log")

            # Alive -> no action
            res_alive = self._run_watchdog(
                home_dir=tmp,
                repo_dir=repo_dir,
                hygiene_dir=hygiene_dir,
                events_log=events_log,
                alive=True,
            )
            self.assertEqual(0, res_alive.returncode, res_alive.stderr)
            self.assertFalse(os.path.exists(events_log))

            # Dead & no manual_stop -> relaunch
            res_dead = self._run_watchdog(
                home_dir=tmp,
                repo_dir=repo_dir,
                hygiene_dir=hygiene_dir,
                events_log=events_log,
                alive=False,
            )
            self.assertEqual(0, res_dead.returncode, res_dead.stderr)
            with open(events_log, "r", encoding="utf-8") as fh:
                lines = [ln.strip() for ln in fh.readlines() if ln.strip()]
            self.assertEqual(["restart"], lines)

    def test_installer_idempotent_in_temp_home_and_systemd_units_valid(self) -> None:
        with tempfile.TemporaryDirectory() as fake_home:
            env = os.environ.copy()
            env["HOME"] = fake_home
            env.pop("ATT_HYGIENE_DIR", None)

            # Dry-run creates nothing
            dry = subprocess.run(
                ["bash", INSTALLER_SH, "--dry-run", "--no-enable"],
                env=env,
                capture_output=True,
                text=True,
                timeout=10,
            )
            self.assertEqual(0, dry.returncode, dry.stderr)
            self.assertFalse(os.path.exists(os.path.join(fake_home, ".local", "bin", "att-antigravity-watchdog.sh")))

            # Run twice with --no-enable to verify idempotency
            for _ in range(2):
                res = subprocess.run(
                    ["bash", INSTALLER_SH, "--no-enable"],
                    env=env,
                    capture_output=True,
                    text=True,
                    timeout=10,
                )
                self.assertEqual(0, res.returncode, res.stderr)

            dst_script = os.path.join(fake_home, ".local", "bin", "att-antigravity-watchdog.sh")
            dst_service = os.path.join(fake_home, ".config", "systemd", "user", "att-antigravity-watchdog.service")
            dst_timer = os.path.join(fake_home, ".config", "systemd", "user", "att-antigravity-watchdog.timer")
            cache_dir = os.path.join(fake_home, ".cache", "att_host_hygiene")
            marker = os.path.join(cache_dir, "helper_installed")

            self.assertTrue(os.path.isfile(dst_script))
            self.assertTrue(os.stat(dst_script).st_mode & stat.S_IXUSR)
            self.assertTrue(os.path.isfile(dst_service))
            self.assertTrue(os.path.isfile(dst_timer))
            self.assertTrue(os.path.isfile(marker))

            # Companion host_memory_hygiene.py must recognize helper_installed
            installed, src = hygiene.is_external_helper_installed(cache_dir=cache_dir)
            self.assertTrue(installed)
            self.assertEqual(f"marker:{marker}", src)

            with open(SERVICE_FILE, "r", encoding="utf-8") as fh:
                svc = fh.read()
            self.assertIn("KillMode=process", svc)
            self.assertIn("ExecStart=%h/.local/bin/att-antigravity-watchdog.sh", svc)

            with open(TIMER_FILE, "r", encoding="utf-8") as fh:
                tmr = fh.read()
            self.assertIn("OnBootSec=60s", tmr)
            self.assertIn("OnUnitActiveSec=60s", tmr)

    def test_ac1_setup_earlyoom_zram_dry_run_emits_critical_daemon_protection(self) -> None:
        res = subprocess.run(
            ["bash", SETUP_EARLYOOM_SH, "--dry-run"],
            capture_output=True,
            text=True,
            timeout=10,
        )
        self.assertEqual(0, res.returncode, res.stderr)
        out = res.stdout
        self.assertIn("-m 5 -s 10", out)
        self.assertIn("--avoid", out)
        self.assertIn("--prefer", out)
        self.assertIn("systemd-zram-generator", out)
        self.assertIn("[zram0]", out)

        avoid_match = re.search(r'--avoid\s+([^\s"]+)', out)
        prefer_match = re.search(r'--prefer\s+([^\s"]+)', out)
        self.assertIsNotNone(avoid_match, f"Missing --avoid regex in output:\n{out}")
        self.assertIsNotNone(prefer_match, f"Missing --prefer regex in output:\n{out}")
        avoid_re = re.compile(avoid_match.group(1))
        prefer_re = re.compile(prefer_match.group(1))

        # Verify 15-byte Linux /proc/<pid>/comm names match --avoid and --prefer accurately.
        for comm in (
            "systemd",
            "systemd-journal",
            "systemd-journald",
            "snapd",
            "gnome-shell",
            "sshd",
            "dbus-daemon",
        ):
            self.assertIsNotNone(avoid_re.search(comm), f"--avoid regex {avoid_re.pattern!r} failed to match {comm!r}")
            self.assertIsNone(prefer_re.search(comm), f"--prefer regex unexpectedly matched protected {comm!r}")

        for comm in (
            "language_server",
            "java",
            "gradle",
            "qemu-system-x86",
            "qemu-system-x86_64",
        ):
            self.assertIsNotNone(prefer_re.search(comm), f"--prefer regex {prefer_re.pattern!r} failed to match {comm!r}")
            self.assertIsNone(avoid_re.search(comm), f"--avoid regex unexpectedly matched hog {comm!r}")

        chk = subprocess.run(
            ["bash", SETUP_EARLYOOM_SH, "--check"],
            capture_output=True,
            text=True,
            timeout=10,
        )
        self.assertEqual(0, chk.returncode, chk.stderr)
        self.assertIn("host_memory_hygiene.py", chk.stdout)

    def test_find_antigravity_pids_ignores_unrelated_language_server_processes(self) -> None:
        with open(WATCHDOG_SH, "r", encoding="utf-8") as fh:
            script_src = fh.read()

        pgrep_match = re.search(r"find_antigravity_pids\(\).*?pgrep -u \"\$uid\" -f '([^']+)'", script_src, re.DOTALL)
        self.assertIsNotNone(pgrep_match, "Could not locate pgrep -f regex inside find_antigravity_pids")
        proc_re = re.compile(pgrep_match.group(1))

        # Positive matches: genuine Antigravity Electron and language_server invocations
        for cmdline in (
            "/snap/antigravity/89/opt/antigravity/antigravity --type=renderer --lang=de",
            "/snap/antigravity/89/opt/antigravity/resources/bin/language_server --standalone",
            "/opt/antigravity/antigravity",
            "/opt/antigravity/resources/bin/language_server --standalone",
        ):
            self.assertIsNotNone(proc_re.search(cmdline), f"Expected Antigravity regex to match {cmdline!r}")

        # Negative matches: unrelated shells, scripts, and other IDE language servers
        for cmdline in (
            "bash -c sleep 30 # language_server",
            "bash -c echo /snap/antigravity/89/opt/antigravity/resources/bin/language_server",
            "/usr/bin/kotlin-language-server --stdio",
            "/home/rainer/.local/bin/att-antigravity-watchdog.sh",
            "python3 tools/host_memory_hygiene.py --process-name language_server",
        ):
            self.assertIsNone(proc_re.search(cmdline), f"Antigravity regex must NOT match unrelated {cmdline!r}")

        # Live subprocess check: spawn an unrelated bash process whose cmdline mentions language_server
        # and verify find_antigravity_pids() never returns its PID.
        decoy = subprocess.Popen(
            ["bash", "-c", "sleep 20 # /opt/other-ide/language_server /snap/antigravity/fake"],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        try:
            res = subprocess.run(
                ["bash", "-c", f'source "{WATCHDOG_SH}" && find_antigravity_pids'],
                capture_output=True,
                text=True,
                timeout=10,
            )
            self.assertEqual(0, res.returncode, res.stderr)
            matched_pids = {ln.strip() for ln in res.stdout.splitlines() if ln.strip()}
            self.assertNotIn(str(decoy.pid), matched_pids)
        finally:
            decoy.terminate()
            decoy.wait(timeout=5)


if __name__ == "__main__":
    unittest.main()
