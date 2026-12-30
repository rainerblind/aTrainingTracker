#!/usr/bin/env python3
"""
test_agent_emulator.py - Unit Test Suite for Android Emulator Lifecycle & Guardrail (ATT-6506 / TST-TST-004)

Validates:
- TST-TST-004.1: ADB device table parsing and multi-device prioritization
- TST-TST-004.2: Physical-phone guardrail and agent mode rejection
- TST-TST-004.3: Emulator lifecycle auto-boot and app configuration command generation
- TST-TST-004.4: Database seeding and extraction pipeline commands
- TST-TST-004.5: Governance rules and agent skills Two-Tier policy parity
- TST-TST-004.6: Python standard library compliance (TST-PRO-005.6)
"""

import ast
import os
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import MagicMock, patch

# Ensure device_testing and tools directories are in sys.path
TOOLS_DIR = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.dirname(TOOLS_DIR)
_GOVERNANCE_TOOLS_DIR = os.path.join(REPO_ROOT, "tools")
for _p in (TOOLS_DIR, _GOVERNANCE_TOOLS_DIR):
    if _p not in sys.path:
        sys.path.insert(0, _p)

import agent_emulator
from verify_requirement_governance import tst
from agent_emulator import (
    AdbDevice,
    CORE_DATABASES,
    CORE_PERMISSIONS,
    DEFAULT_AVD,
    DEFAULT_PACKAGE,
    TARGET_SERIAL,
    configure_app,
    ensure_emulator,
    is_boot_completed,
    parse_adb_devices,
    resolve_target_device,
    seed_db,
    sync_from_physical,
    tune_emulator_settings,
)


SAMPLE_ADB_OUTPUT = """List of devices attached
66020DLCR002FL         device usb:1-5.1 product:frankel model:Pixel_10 device:frankel transport_id:7
emulator-5554          device product:sdk_gphone64_x86_64 model:sdk_gphone64_x86_64 device:emu64x transport_id:8
emulator-5556          offline transport_id:9
"""

SAMPLE_PHYSICAL_ONLY_OUTPUT = """List of devices attached
66020DLCR002FL         device usb:1-5.1 product:frankel model:Pixel_10 device:frankel transport_id:7
"""

SAMPLE_EMULATOR_ONLY_OUTPUT = """List of devices attached
emulator-5554          device product:sdk_gphone64_x86_64 model:sdk_gphone64_x86_64 device:emu64x transport_id:8
"""


class TestAdbDeviceParsing(unittest.TestCase):
    """TST-TST-004.1: ADB Device Table Parsing & Multi-Device Prioritization."""

    def test_parse_adb_devices_partitions_devices_correctly(self):
        devices = parse_adb_devices(SAMPLE_ADB_OUTPUT)
        self.assertEqual(len(devices), 3)

        dev0 = devices[0]
        self.assertEqual(dev0.serial, "66020DLCR002FL")
        self.assertEqual(dev0.state, "device")
        self.assertFalse(dev0.is_emulator)
        self.assertEqual(dev0.model, "Pixel_10")
        self.assertEqual(dev0.product, "frankel")

        dev1 = devices[1]
        self.assertEqual(dev1.serial, "emulator-5554")
        self.assertEqual(dev1.state, "device")
        self.assertTrue(dev1.is_emulator)
        self.assertEqual(dev1.model, "sdk_gphone64_x86_64")

        dev2 = devices[2]
        self.assertEqual(dev2.serial, "emulator-5556")
        self.assertEqual(dev2.state, "offline")
        self.assertTrue(dev2.is_emulator)

    @patch("agent_emulator.get_adb_devices")
    def test_multi_device_resolution_prioritizes_emulator_5554(self, mock_get_devices):
        mock_get_devices.return_value = parse_adb_devices(SAMPLE_ADB_OUTPUT)
        # When both physical phone and emulator are present, defaults to emulator-5554
        resolved = resolve_target_device(device_serial=None, agent_mode=False)
        self.assertEqual(resolved, TARGET_SERIAL)

    @patch("agent_emulator.get_adb_devices")
    def test_multi_device_resolution_in_agent_mode_prioritizes_emulator(self, mock_get_devices):
        mock_get_devices.return_value = parse_adb_devices(SAMPLE_ADB_OUTPUT)
        resolved = resolve_target_device(device_serial=None, agent_mode=True)
        self.assertEqual(resolved, TARGET_SERIAL)


class TestPhysicalGuardrail(unittest.TestCase):
    """TST-TST-004.2: Physical-Phone Protection & Agent Mode Rejection."""

    @patch("agent_emulator.get_adb_devices")
    def test_agent_mode_rejects_physical_device_when_no_emulator(self, mock_get_devices):
        mock_get_devices.return_value = parse_adb_devices(SAMPLE_PHYSICAL_ONLY_OUTPUT)
        with self.assertRaises(RuntimeError) as ctx:
            resolve_target_device(device_serial=None, agent_mode=True)
        self.assertIn("Physical-Phone Guardrail Violation", str(ctx.exception))
        self.assertIn("no Android emulator is running", str(ctx.exception))

    @patch("agent_emulator.get_adb_devices")
    def test_agent_mode_rejects_explicit_physical_serial(self, mock_get_devices):
        mock_get_devices.return_value = parse_adb_devices(SAMPLE_ADB_OUTPUT)
        with self.assertRaises(RuntimeError) as ctx:
            resolve_target_device(device_serial="66020DLCR002FL", agent_mode=True)
        self.assertIn("Physical-Phone Guardrail Violation", str(ctx.exception))
        self.assertIn("is a physical USB device", str(ctx.exception))

    @patch("agent_emulator.get_adb_devices")
    def test_agent_mode_allows_explicit_emulator_serial(self, mock_get_devices):
        mock_get_devices.return_value = parse_adb_devices(SAMPLE_ADB_OUTPUT)
        target = resolve_target_device(device_serial="emulator-5554", agent_mode=True)
        self.assertEqual(target, "emulator-5554")

    @patch("agent_emulator.get_adb_devices")
    def test_human_mode_allows_physical_device_when_no_emulator(self, mock_get_devices):
        mock_get_devices.return_value = parse_adb_devices(SAMPLE_PHYSICAL_ONLY_OUTPUT)
        target = resolve_target_device(device_serial=None, agent_mode=False)
        self.assertEqual(target, "66020DLCR002FL")

    @patch.dict(os.environ, {"ATT_AGENT_MODE": "1"}, clear=False)
    @patch("agent_emulator.get_adb_devices")
    def test_att_agent_mode_env_var_activates_guardrail(self, mock_get_devices):
        mock_get_devices.return_value = parse_adb_devices(SAMPLE_PHYSICAL_ONLY_OUTPUT)
        with self.assertRaises(RuntimeError) as ctx:
            resolve_target_device(device_serial=None, agent_mode=None)
        self.assertIn("Physical-Phone Guardrail Violation", str(ctx.exception))


class TestLifecycleAndConfigCommands(unittest.TestCase):
    """TST-TST-004.3: Emulator Lifecycle & Configuration Command Generation."""

    @patch("subprocess.run")
    def test_is_boot_completed_checks_sys_boot_completed_property(self, mock_run):
        mock_run.return_value = MagicMock(stdout="1\n", returncode=0)
        self.assertTrue(is_boot_completed("emulator-5554"))
        mock_run.assert_called_with(
            ["adb", "-s", "emulator-5554", "shell", "getprop", "sys.boot_completed"],
            capture_output=True,
            text=True,
            timeout=5,
        )

        mock_run.return_value = MagicMock(stdout="0\n", returncode=0)
        self.assertFalse(is_boot_completed("emulator-5554"))

    @patch("subprocess.run")
    def test_tune_emulator_settings_disables_animations_and_unlocks(self, mock_run):
        tune_emulator_settings("emulator-5554")
        calls = [c[0][0] for c in mock_run.call_args_list]

        # Keyguard unlock
        self.assertIn(["adb", "-s", "emulator-5554", "shell", "input", "keyevent", "82"], calls)
        # Animation scales 0.0
        self.assertIn(["adb", "-s", "emulator-5554", "shell", "settings", "put", "global", "window_animation_scale", "0.0"], calls)
        self.assertIn(["adb", "-s", "emulator-5554", "shell", "settings", "put", "global", "transition_animation_scale", "0.0"], calls)
        self.assertIn(["adb", "-s", "emulator-5554", "shell", "settings", "put", "global", "animator_duration_scale", "0.0"], calls)

    @patch("subprocess.run")
    def test_configure_app_grants_permissions_and_mock_location(self, mock_run):
        configure_app("emulator-5554", package="com.atrainingtracker.debug")
        calls = [c[0][0] for c in mock_run.call_args_list]

        for perm in CORE_PERMISSIONS:
            self.assertIn(["adb", "-s", "emulator-5554", "shell", "pm", "grant", "com.atrainingtracker.debug", perm], calls)

        # Mock location appops
        self.assertIn(["adb", "-s", "emulator-5554", "shell", "appops", "set", "com.atrainingtracker.debug", "android:mock_location", "allow"], calls)
        self.assertIn(["adb", "-s", "emulator-5554", "shell", "appops", "set", "2000", "android:mock_location", "allow"], calls)

    @patch("agent_emulator.is_boot_completed", return_value=True)
    @patch("agent_emulator.tune_emulator_settings")
    @patch("agent_emulator.get_adb_devices")
    def test_ensure_emulator_returns_running_instance(self, mock_devices, mock_tune, mock_boot):
        mock_devices.return_value = parse_adb_devices(SAMPLE_EMULATOR_ONLY_OUTPUT)
        serial = ensure_emulator(target_serial="emulator-5554")
        self.assertEqual(serial, "emulator-5554")
        mock_tune.assert_called_once_with("emulator-5554", "adb")


class TestDatabaseSeeding(unittest.TestCase):
    """TST-TST-004.4: Database Seeding & Extraction Pipeline."""

    @patch("os.path.isdir", return_value=True)
    @patch("os.path.isfile", return_value=True)
    @patch("os.path.getsize", return_value=1024)
    @patch("subprocess.run")
    def test_seed_db_pushes_via_tmp_and_run_as(self, mock_run, mock_size, mock_isfile, mock_isdir):
        mock_run.return_value = MagicMock(returncode=0)
        seeded = seed_db(target_serial="emulator-5554", golden_dir="/fake/golden", package="com.atrainingtracker.debug")
        self.assertEqual(seeded, CORE_DATABASES)

        calls = [c[0][0] for c in mock_run.call_args_list]
        # Verify tmp push call
        self.assertTrue(any(c[:5] == ["adb", "-s", "emulator-5554", "push", "/fake/golden/WorkoutSummaries.db"] for c in calls))
        # Verify run-as install call
        self.assertTrue(any("run-as com.atrainingtracker.debug cp /data/local/tmp/WorkoutSummaries.db" in str(c) for c in calls))

    @patch("os.makedirs")
    @patch("agent_emulator.get_adb_devices")
    @patch("subprocess.run")
    def test_sync_from_physical_streams_via_run_as_cat(self, mock_run, mock_devices, mock_makedirs):
        mock_devices.return_value = parse_adb_devices(SAMPLE_PHYSICAL_ONLY_OUTPUT)
        mock_run.return_value = MagicMock(returncode=0, stdout=b"SQLITE_DATA_BINARY")

        with patch("builtins.open", unittest.mock.mock_open()) as mock_file:
            synced = sync_from_physical(golden_dir="/fake/golden", package="com.atrainingtracker.debug")
            self.assertEqual(synced, CORE_DATABASES)
            mock_run.assert_called()
            # Verify exec-out run-as cat command
            last_cmd = mock_run.call_args_list[0][0][0]
            self.assertEqual(last_cmd[:6], ["adb", "-s", "66020DLCR002FL", "exec-out", "run-as", "com.atrainingtracker.debug"])


class TestGovernanceParity(unittest.TestCase):
    """TST-TST-004.5: Governance & Skills Two-Tier Policy Parity."""

    def test_aspice_governance_enforces_two_tier_policy(self):
        gov_path = os.path.join(REPO_ROOT, ".agents", "rules", "aspice_governance.md")
        with open(gov_path, "r", encoding="utf-8") as f:
            content = f.read()

        self.assertIn("Two-Tier Device Policy", content)
        self.assertIn("emulator-5554", content)
        self.assertIn("agent_emulator.py ensure", content)
        self.assertIn("Pixel 10", content)
        self.assertIn("Ceremony 2", content)
        self.assertIn("REQ-TST-004", content)

    def test_stage5_verification_skill_enforces_emulator_for_agents(self):
        skill_path = os.path.join(REPO_ROOT, ".agents", "skills", "stage5-verification", "SKILL.md")
        with open(skill_path, "r", encoding="utf-8") as f:
            content = f.read()

        self.assertIn("Two-Tier Device Policy", content)
        self.assertIn("emulator-5554", content)
        self.assertIn("agent_emulator.py ensure", content)
        self.assertIn("ANDROID_SERIAL=emulator-5554", content)
        self.assertIn("Ceremony 2", content)

    def test_sprint_planner_skill_enforces_physical_phone_for_ceremony2(self):
        skill_path = os.path.join(REPO_ROOT, ".agents", "skills", "sprint-planner", "SKILL.md")
        with open(skill_path, "r", encoding="utf-8") as f:
            content = f.read()

        self.assertIn("Pixel 10", content)
        self.assertIn("Two-Tier Device Policy", content)
        self.assertIn("REQ-TST-004", content)

    def test_ui_designer_skill_enforces_emulator_policy(self):
        skill_path = os.path.join(REPO_ROOT, ".agents", "skills", "ui-designer", "SKILL.md")
        with open(skill_path, "r", encoding="utf-8") as f:
            content = f.read()

        self.assertIn("emulator-5554", content)
        self.assertIn("agent_emulator.py ensure", content)

    def test_project_protocol_documents_two_tier_policy(self):
        proto_path = os.path.join(REPO_ROOT, "docs", "project_protocol.md")
        with open(proto_path, "r", encoding="utf-8") as f:
            content = f.read()

        self.assertIn("Two-Tier Device Verification Policy", content)
        self.assertIn("emulator-5554", content)
        self.assertIn("Pixel 10", content)
        self.assertIn("REQ-TST-004", content)

    def test_pixel10_debug_heap_hygiene_workflow_documented(self):
        """TST-STB-022.4: Periodic Pixel 10 debug_heap & debug_hprof triage/cleanup CLI recipe in sprint-planner skill (ATT-10410)."""
        skill_path = os.path.join(REPO_ROOT, ".agents", "skills", "sprint-planner", "SKILL.md")
        with open(skill_path, "r", encoding="utf-8") as f:
            content = f.read()
        self.assertIn("files/debug_hprof/", content)
        self.assertIn("files/debug_heap/", content)
        self.assertIn("ATT-235", content)
        self.assertIn("run-as com.atrainingtracker.debug rm", content)

    def test_stage6_warm_worktree_non_ui_skip_and_telemetry_documented(self):
        """ATT-9581 / ATT-10410: Stage 6 skill documents warm verify, non-UI skip, and lock telemetry CLI recipes."""
        skill_path = os.path.join(REPO_ROOT, ".agents", "skills", "stage6-final-review", "SKILL.md")
        with open(skill_path, "r", encoding="utf-8") as f:
            content = f.read()
        self.assertIn("--verify-warm", content)
        self.assertIn("att_wt_verify_warm", content)
        self.assertIn("check-install-required", content)
        self.assertIn("att_emulator_lock_telemetry.jsonl", content)


class TestStdlibCompliance(unittest.TestCase):
    """TST-TST-004.6: Python Standard Library Compliance."""

    def test_agent_emulator_imports_only_standard_library(self):
        script_path = os.path.join(TOOLS_DIR, "agent_emulator.py")
        with open(script_path, "r", encoding="utf-8") as f:
            tree = ast.parse(f.read(), filename="agent_emulator.py")

        allowed_stdlib = {
            "argparse",
            "contextlib",
            "fcntl",
            "os",
            "re",
            "shutil",
            "subprocess",
            "sys",
            "time",
            "typing",
            "json",
            "xml",
        }

        imported_modules = set()
        for node in ast.walk(tree):
            if isinstance(node, ast.Import):
                for alias in node.names:
                    imported_modules.add(alias.name.split(".")[0])
            elif isinstance(node, ast.ImportFrom):
                if node.module:
                    imported_modules.add(node.module.split(".")[0])

        for mod in imported_modules:
            self.assertIn(
                mod,
                allowed_stdlib,
                f"Disallowed third-party dependency '{mod}' found in agent_emulator.py (violates TST-PRO-005.6)",
            )


class TestEmulatorSessionLock(unittest.TestCase):
    """Tests for exclusive POSIX /tmp/att_emulator.lock session serialization."""

    def setUp(self):
        self.tmp_dir = tempfile.mkdtemp(prefix="test_emu_lock_")
        self.lock_file = os.path.join(self.tmp_dir, "emu.lock")

    def tearDown(self):
        import shutil
        shutil.rmtree(self.tmp_dir, ignore_errors=True)

    def test_concurrent_processes_are_strictly_serialized(self):
        """Two concurrent 'agent_emulator.py exec' processes must never overlap."""
        import subprocess
        import time

        events_file = os.path.join(self.tmp_dir, "events.log")
        script = os.path.join(os.path.dirname(__file__), "agent_emulator.py")
        worker_py = (
            "import sys, time; "
            f"f=open({events_file!r}, 'a'); "
            "wid=sys.argv[1]; "
            "f.write(f'{wid}:start:{time.monotonic():.4f}\\n'); f.flush(); "
            "time.sleep(0.35); "
            "f.write(f'{wid}:end:{time.monotonic():.4f}\\n'); f.flush(); f.close()"
        )
        env = os.environ.copy()
        env.pop("ATT_EMULATOR_LOCK_HELD", None)
        env.pop("ATT_SPRINT_LOCK_HELD", None)

        p1 = subprocess.Popen(
            [sys.executable, script, "exec", "--lock-file", self.lock_file, "--timeout", "10", "--", sys.executable, "-c", worker_py, "W1"],
            env=env,
        )
        time.sleep(0.05)
        p2 = subprocess.Popen(
            [sys.executable, script, "exec", "--lock-file", self.lock_file, "--timeout", "10", "--", sys.executable, "-c", worker_py, "W2"],
            env=env,
        )
        rc1 = p1.wait(timeout=15)
        rc2 = p2.wait(timeout=15)
        self.assertEqual(rc1, 0)
        self.assertEqual(rc2, 0)

        with open(events_file, "r", encoding="utf-8") as f:
            lines = [line.strip().split(":") for line in f if line.strip()]
        self.assertEqual(len(lines), 4)
        # Strict non-overlapping execution: first worker must finish before second starts
        first_worker = lines[0][0]
        second_worker = lines[2][0]
        self.assertNotEqual(first_worker, second_worker)
        self.assertEqual(lines[1][0], first_worker)
        self.assertEqual(lines[1][1], "end")
        self.assertEqual(lines[2][1], "start")
        self.assertEqual(lines[3][0], second_worker)
        self.assertEqual(lines[3][1], "end")

    def test_lock_timeout_raises_when_busy(self):
        """Acquiring an already-held lock beyond timeout raises TimeoutError."""
        import fcntl

        fd = os.open(self.lock_file, os.O_CREAT | os.O_RDWR, 0o666)
        try:
            fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
            with self.assertRaises(TimeoutError):
                with agent_emulator.emulator_session_lock(
                    lock_path=self.lock_file,
                    timeout_sec=0.15,
                    poll_interval_sec=0.05,
                ):
                    pass
        finally:
            fcntl.flock(fd, fcntl.LOCK_UN)
            os.close(fd)

    def test_lock_order_inversion_is_rejected(self):
        """Calling emulator_session_lock while ATT_SPRINT_LOCK_HELD=1 must fail fast."""
        with patch.dict(os.environ, {"ATT_SPRINT_LOCK_HELD": "1"}, clear=False):
            os.environ.pop("ATT_EMULATOR_LOCK_HELD", None)
            with self.assertRaises(RuntimeError) as ctx:
                with agent_emulator.emulator_session_lock(lock_path=agent_emulator.DEFAULT_EMULATOR_LOCK):
                    pass
            self.assertIn("Lock-order inversion", str(ctx.exception))

    def test_reentrant_default_lock_when_env_set(self):
        """Nested calls when ATT_EMULATOR_LOCK_HELD=1 and owner PID matches must not self-deadlock."""
        with patch.dict(
            os.environ,
            {
                "ATT_EMULATOR_LOCK_HELD": "1",
                "ATT_EMULATOR_LOCK_OWNER_PID": str(os.getpid()),
            },
            clear=False,
        ):
            entered = False
            with agent_emulator.emulator_session_lock(lock_path=agent_emulator.DEFAULT_EMULATOR_LOCK, timeout_sec=0.1):
                entered = True
            self.assertTrue(entered)

    def test_exec_locked_session_propagates_exit_code_and_releases_lock(self):
        """Non-zero child exit code is propagated and lock is released afterward."""
        rc = agent_emulator.exec_locked_session(
            cmd=[sys.executable, "-c", "import sys; sys.exit(7)"],
            ensure=False,
            lock_path=self.lock_file,
            lock_timeout_sec=5.0,
        )
        self.assertEqual(rc, 7)
        # Lock must be free immediately after child failure
        with agent_emulator.emulator_session_lock(lock_path=self.lock_file, timeout_sec=0.5):
            pass


class TestStage6InstallClassifier(unittest.TestCase):
    """ATT-9581: Non-UI diff classification & redundant installDebug skip."""

    def test_non_ui_diffs_do_not_require_install_debug(self):
        non_ui_cases = [
            ["device_testing/agent_emulator.py", "device_testing/test_agent_emulator.py", ".agents/skills/stage6-final-review/SKILL.md"],
            ["app/src/test/java/com/atrainingtracker/trainingtracker/domain/ZoneCalculatorTest.kt"],
            [
                "app/src/main/java/com/atrainingtracker/trainingtracker/domain/ZoneCalculator.kt",
                "app/src/main/java/com/atrainingtracker/trainingtracker/physiology/HrZoneMath.kt",
            ],
            ["docs/architecture.md", "README.md"],
        ]
        for files in non_ui_cases:
            res = agent_emulator.classify_stage6_install_need(files)
            self.assertFalse(res["install_required"], f"Expected skip for {files}, got {res}")
            self.assertEqual(res["matched_files"], [])

    def test_ui_and_runtime_diffs_require_install_debug(self):
        ui_cases = [
            ["app/src/main/java/com/atrainingtracker/trainingtracker/ui/settings/RadarSettingsScreen.kt"],
            ["app/src/main/java/com/atrainingtracker/trainingtracker/activities/MainActivityWithNavigation.kt"],
            ["app/src/main/java/com/atrainingtracker/trainingtracker/fragments/TrackingFragment.java"],
            ["app/src/main/AndroidManifest.xml"],
            ["app/src/main/res/values/strings.xml"],
            ["app/src/main/java/com/atrainingtracker/banalservice/BANALService.java"],
            ["app/src/main/java/com/atrainingtracker/trainingtracker/tracker/TrackerService.java"],
            ["app/build.gradle"],
        ]
        for files in ui_cases:
            res = agent_emulator.classify_stage6_install_need(files)
            self.assertTrue(res["install_required"], f"Expected install_required=True for {files}, got {res}")
            self.assertGreaterEqual(len(res["matched_files"]), 1)

    def test_composable_symbol_in_util_package_triggers_install_required(self):
        with tempfile.TemporaryDirectory() as tmp:
            util_dir = os.path.join(tmp, "app", "src", "main", "java", "com", "atrainingtracker", "util")
            os.makedirs(util_dir, exist_ok=True)
            rel = "app/src/main/java/com/atrainingtracker/util/PillHelper.kt"
            with open(os.path.join(tmp, rel), "w", encoding="utf-8") as f:
                f.write("@Composable\nfun PillHelper() {}\n")
            res = agent_emulator.classify_stage6_install_need([rel], repo_root=tmp)
            self.assertTrue(res["install_required"])
            self.assertEqual(res["matched_files"][0]["reason"], "android_runtime_or_compose_symbol")

    def test_cli_check_install_required_and_exec_skip_if_non_ui(self):
        import json

        with tempfile.TemporaryDirectory() as tmp:
            subprocess.run(["git", "init", "-b", "sprint/test", tmp], check=True, capture_output=True)
            subprocess.run(["git", "config", "user.name", "Tester"], cwd=tmp, check=True)
            subprocess.run(["git", "config", "user.email", "tester@example.com"], cwd=tmp, check=True)
            os.makedirs(os.path.join(tmp, "tools"), exist_ok=True)
            with open(os.path.join(tmp, "tools", "helper.py"), "w") as f:
                f.write("x = 1\n")
            subprocess.run(["git", "add", "."], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-m", "base"], cwd=tmp, check=True, capture_output=True)

            # Non-UI branch
            subprocess.run(["git", "checkout", "-b", "feature/non-ui"], cwd=tmp, check=True, capture_output=True)
            with open(os.path.join(tmp, "tools", "helper.py"), "w") as f:
                f.write("x = 2\n")
            subprocess.run(["git", "add", "."], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-m", "non-ui"], cwd=tmp, check=True, capture_output=True)

            script = os.path.join(TOOLS_DIR, "agent_emulator.py")
            chk = subprocess.run(
                [
                    sys.executable,
                    script,
                    "check-install-required",
                    "--base",
                    "sprint/test",
                    "--head",
                    "feature/non-ui",
                    "--repo-root",
                    tmp,
                    "--json",
                ],
                capture_output=True,
                text=True,
                check=True,
            )
            payload = json.loads(chk.stdout)
            self.assertFalse(payload["install_required"])

            # exec --skip-if-non-ui skips running command and never touches lock file
            sentinel = os.path.join(tmp, "ran.txt")
            lock_file = os.path.join(tmp, "emu.lock")
            rc = agent_emulator.exec_locked_session(
                cmd=[sys.executable, "-c", f"open({sentinel!r}, 'w').write('ran')"],
                ensure=False,
                lock_path=lock_file,
                skip_if_non_ui=True,
                base_ref="sprint/test",
                head_ref="feature/non-ui",
                repo_root=tmp,
            )
            self.assertEqual(rc, 0)
            self.assertFalse(os.path.exists(sentinel))
            self.assertFalse(os.path.exists(lock_file))

            # UI branch executes normally
            subprocess.run(["git", "checkout", "-b", "feature/ui", "sprint/test"], cwd=tmp, check=True, capture_output=True)
            ui_dir = os.path.join(tmp, "app", "src", "main", "res", "values")
            os.makedirs(ui_dir, exist_ok=True)
            with open(os.path.join(ui_dir, "strings.xml"), "w") as f:
                f.write("<resources/>\n")
            subprocess.run(["git", "add", "."], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-m", "ui"], cwd=tmp, check=True, capture_output=True)

            rc_ui = agent_emulator.exec_locked_session(
                cmd=[sys.executable, "-c", f"open({sentinel!r}, 'w').write('ran')"],
                ensure=False,
                lock_path=lock_file,
                skip_if_non_ui=True,
                base_ref="sprint/test",
                head_ref="feature/ui",
                repo_root=tmp,
            )
            self.assertEqual(rc_ui, 0)
            self.assertTrue(os.path.isfile(sentinel))


class TestEmulatorLockTelemetry(unittest.TestCase):
    """ATT-9581: Lock wait duration stderr logging and JSONL telemetry for Option 2 Gate."""

    def test_contended_lock_logs_wait_to_stderr_and_records_jsonl_telemetry(self):
        import fcntl
        import json
        import time

        with tempfile.TemporaryDirectory() as tmp:
            lock_file = os.path.join(tmp, "emu.lock")
            tel_file = os.path.join(tmp, "telemetry.jsonl")
            script = os.path.join(TOOLS_DIR, "agent_emulator.py")

            # Hold lock briefly in child, then launch second child that must wait
            holder = subprocess.Popen(
                [
                    sys.executable,
                    script,
                    "exec",
                    "--lock-file",
                    lock_file,
                    "--telemetry-file",
                    tel_file,
                    "--timeout",
                    "10",
                    "--",
                    sys.executable,
                    "-c",
                    "import time; time.sleep(0.35)",
                ],
                stderr=subprocess.PIPE,
                text=True,
            )
            time.sleep(0.08)
            waiter = subprocess.Popen(
                [
                    sys.executable,
                    script,
                    "exec",
                    "--lock-file",
                    lock_file,
                    "--telemetry-file",
                    tel_file,
                    "--timeout",
                    "10",
                    "--",
                    sys.executable,
                    "-c",
                    "pass",
                ],
                stderr=subprocess.PIPE,
                text=True,
            )
            _, holder_err = holder.communicate(timeout=15)
            _, waiter_err = waiter.communicate(timeout=15)
            self.assertEqual(holder.returncode, 0)
            self.assertEqual(waiter.returncode, 0)

            self.assertIn("[emulator-lock] Acquired", waiter_err)
            self.assertIn("contended=true", waiter_err)

            with open(tel_file, "r", encoding="utf-8") as f:
                entries = [json.loads(line) for line in f if line.strip()]
            self.assertEqual(len(entries), 2)
            self.assertTrue(any(e["contended"] and e["wait_sec"] >= 0.1 and not e["timed_out"] for e in entries))

            # Verify timeout also appends timed_out=True telemetry
            fd = os.open(lock_file, os.O_CREAT | os.O_RDWR, 0o666)
            try:
                fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
                with self.assertRaises(TimeoutError):
                    with agent_emulator.emulator_session_lock(
                        lock_path=lock_file,
                        timeout_sec=0.12,
                        poll_interval_sec=0.04,
                        telemetry_path=tel_file,
                    ):
                        pass
            finally:
                fcntl.flock(fd, fcntl.LOCK_UN)
                os.close(fd)

            stats = subprocess.run(
                [sys.executable, script, "lock-stats", "--telemetry-file", tel_file, "--json"],
                capture_output=True,
                text=True,
                check=True,
            )
            summary = json.loads(stats.stdout)
            self.assertEqual(summary["total_sessions"], 3)
            self.assertGreaterEqual(summary["contended_sessions"], 2)
            self.assertEqual(summary["timeouts"], 1)
            self.assertGreater(summary["max_wait_sec"], 0.1)


class TestMultiScreenHygieneAndApi26To30(unittest.TestCase):
    """ATT-10130 / C49-11: Multi-screen sweep plan (>= 28 states), pre-test hygiene, and API 26-30 check."""

    @tst("TST-PRO-135.1")
    def test_build_multi_screen_sweep_plan_covers_28_plus_states_and_all_categories(self):
        plan = agent_emulator.build_multi_screen_sweep_plan()
        self.assertGreaterEqual(len(plan), 28)
        categories = {step["category"] for step in plan}
        for required_cat in ("start", "drawer", "workouts", "hrv", "morning_hrv", "settings", "display", "zones"):
            self.assertIn(required_cat, categories)
        self.assertTrue(any(step["dark_mode"] for step in plan))
        self.assertTrue(any(step["scroll_swipes"] > 0 for step in plan))

        by_screen = {s["screen_id"]: s for s in plan if s["phase"] == "multi_screen_stress"}
        self.assertEqual(by_screen["hrv_scrolled"]["drawer_labels"], ["Periods", "Zeiträume", "Okresy", "期間"])
        self.assertEqual(
            by_screen["morning_hrv_scrolled"]["drawer_labels"],
            ["Fitness & Physiology", "Fitness & Physiologie", "Kondycja i fizjologia", "フィットネスと生理学"],
        )
        self.assertEqual(
            by_screen["morning_hrv_scrolled"]["secondary_tap_labels"],
            ["Measure Morning HRV", "Morgendliche HRV messen", "Zmierz poranne HRV", "朝のHRVを測定"],
        )
        self.assertEqual(
            by_screen["settings_scrolled"]["expand_drawer_group_labels"],
            ["Settings", "Einstellungen", "Ustawienia", "設定"],
        )
        self.assertEqual(
            by_screen["settings_scrolled"]["drawer_labels"],
            ["Expert Settings", "Experten-Einstellungen", "Ustawienia eksperckie", "エキスパート設定"],
        )
        self.assertEqual(by_screen["display_scrolled"]["drawer_labels"], ["Display", "Ekran", "画面"])
        self.assertEqual(
            by_screen["zones"]["drawer_labels"],
            ["Training Zones", "Trainings Zonen", "Strefy treningowe", "トレーニングゾーン"],
        )

    @tst("TST-PRO-135.1")
    def test_execute_multi_screen_sweep_steps_navigates_collapsible_drawer_and_cta_strictly(self):
        cmds = []
        dark_history = []
        state = {"screen": "start", "drawer_open": False, "settings_expanded": False}

        def fake_runner(cmd, **_kwargs):
            cmds.append(list(cmd))
            res = MagicMock()
            res.returncode = 0
            res.stderr = ""
            if "uimode" in cmd:
                dark_history.append(cmd[-1])
                res.stdout = f"Night mode: {cmd[-1]}"
            elif "am" in cmd and "start" in cmd:
                state["screen"] = "start"
                state["drawer_open"] = False
                state["settings_expanded"] = False
                res.stdout = "Status: ok\nComplete\n"
            elif "input" in cmd and "tap" in cmd:
                x, y = int(cmd[-2]), int(cmd[-1])
                if not state["drawer_open"] and y == 120:
                    state["drawer_open"] = True
                elif state["drawer_open"]:
                    if y == 580:
                        state["settings_expanded"] = not state["settings_expanded"]
                    elif y == 220:
                        state["screen"] = "workouts"
                        state["drawer_open"] = False
                    elif y == 340:
                        state["screen"] = "periods"
                        state["drawer_open"] = False
                    elif y == 460:
                        state["screen"] = "athlete_profile"
                        state["drawer_open"] = False
                    elif state["settings_expanded"] and y == 680:
                        state["screen"] = "zones"
                        state["drawer_open"] = False
                    elif state["settings_expanded"] and y == 780:
                        state["screen"] = "display"
                        state["drawer_open"] = False
                    elif state["settings_expanded"] and y == 880:
                        state["screen"] = "expert_settings"
                        state["drawer_open"] = False
                elif state["screen"] == "athlete_profile" and y == 960:
                    state["screen"] = "morning_hrv"
            elif "cat" in cmd:
                if state["drawer_open"]:
                    # Collapsible drawer__settings children only render after tapping Settings header
                    children_xml = ""
                    if state["settings_expanded"]:
                        children_xml = (
                            '<node package="com.atrainingtracker.debug" text="Trainings Zonen" bounds="[40,640][400,720]" />'
                            '<node package="com.atrainingtracker.debug" text="Display" bounds="[40,740][400,820]" />'
                            '<node package="com.atrainingtracker.debug" text="Ekran" bounds="[40,740][400,820]" />'
                            '<node package="com.atrainingtracker.debug" text="画面" bounds="[40,740][400,820]" />'
                            '<node package="com.atrainingtracker.debug" text="Experten-Einstellungen" bounds="[40,840][400,920]" />'
                        )
                    res.stdout = (
                        '<hierarchy rotation="0">'
                        '<node package="com.atrainingtracker.debug" text="Einheiten" bounds="[40,180][400,260]" />'
                        '<node package="com.atrainingtracker.debug" text="Zeiträume" bounds="[40,300][400,380]" />'
                        '<node package="com.atrainingtracker.debug" text="Fitness &amp; Physiologie" bounds="[40,420][400,500]" />'
                        '<node package="com.atrainingtracker.debug" text="Einstellungen" bounds="[40,540][400,620]" />'
                        f"{children_xml}"
                        "</hierarchy>"
                    )
                elif state["screen"] == "athlete_profile":
                    res.stdout = (
                        '<hierarchy rotation="0">'
                        '<node package="com.atrainingtracker.debug" text="Morgendliche HRV messen" bounds="[40,920][500,1000]" />'
                        "</hierarchy>"
                    )
                else:
                    res.stdout = (
                        '<hierarchy rotation="0">'
                        '<node package="com.atrainingtracker.debug" content-desc="Open navigation drawer" bounds="[0,60][120,180]" />'
                        f'<node package="com.atrainingtracker.debug" text="{state["screen"]}" bounds="[40,300][400,380]" />'
                        "</hierarchy>"
                    )
            elif "screencap" in cmd:
                res.stdout = b"\x89PNG\r\n\x1a\nMOCKPNG"
            else:
                res.stdout = ""
            return res

        steps = [
            s for s in agent_emulator.build_multi_screen_sweep_plan()
            if s["phase"] == "multi_screen_stress" and (
                s["locale"] == "de" or s["screen_id"] == "display_scrolled"
            )
        ]
        with tempfile.TemporaryDirectory() as tmpdir:
            res = agent_emulator.execute_multi_screen_sweep_steps(
                serial="emulator-5554",
                avd_name="Pixel_8_Android_15",
                screenshots_dir=tmpdir,
                plan_steps=steps,
                runner=fake_runner,
                sleep_fn=lambda _x: None,
            )
            self.assertEqual(len(res), len(steps))
            self.assertTrue(all(r["passed"] for r in res), res)
            self.assertTrue(all(r["nav_matched"] for r in res), res)
            self.assertTrue(all(os.path.isfile(r["screenshot_path"]) for r in res))
        self.assertIn("yes", dark_history)
        self.assertEqual(dark_history[-1], "no")
        self.assertTrue(any("swipe" in c for c in cmds))
        self.assertTrue(any("tap" in c for c in cmds))

    @tst("TST-PRO-135.1")
    def test_execute_multi_screen_sweep_steps_fails_closed_when_nav_label_missing(self):
        def missing_runner(cmd, **_kwargs):
            res = MagicMock()
            res.returncode = 0
            res.stderr = ""
            if "am" in cmd and "start" in cmd:
                res.stdout = "Status: ok\nComplete\n"
            elif "cat" in cmd:
                res.stdout = (
                    '<hierarchy rotation="0">'
                    '<node package="com.atrainingtracker.debug" content-desc="Open navigation drawer" bounds="[0,60][120,180]" />'
                    '<node package="com.atrainingtracker.debug" text="Einheiten" bounds="[40,180][400,260]" />'
                    '<node package="com.atrainingtracker.debug" text="Einstellungen" bounds="[40,540][400,620]" />'
                    "</hierarchy>"
                )
            elif "screencap" in cmd:
                res.stdout = b"\x89PNG\r\n\x1a\nMOCKPNG"
            else:
                res.stdout = ""
            return res

        bad_step = [
            {
                "phase": "multi_screen_stress",
                "locale": "de",
                "screen_id": "missing_drawer_target",
                "category": "settings",
                "dark_mode": False,
                "scroll_swipes": 0,
                "open_drawer": True,
                "expand_drawer_group_labels": ["Einstellungen"],
                "drawer_labels": ["Nonexistent Screen"],
                "label": "stress_de_missing",
            }
        ]
        cta_missing_step = [
            {
                "phase": "multi_screen_stress",
                "locale": "de",
                "screen_id": "morning_hrv_scrolled",
                "category": "morning_hrv",
                "dark_mode": False,
                "scroll_swipes": 1,
                "open_drawer": True,
                "drawer_labels": ["Einheiten"],
                "secondary_tap_labels": ["Missing Morning HRV CTA"],
                "label": "stress_de_missing_cta",
            }
        ]
        with tempfile.TemporaryDirectory() as tmpdir:
            # Default strict_navigation=True must fail closed before screencap
            strict_res = agent_emulator.execute_multi_screen_sweep_steps(
                serial="emulator-5554",
                avd_name="Pixel_8_Android_15",
                screenshots_dir=tmpdir,
                plan_steps=bad_step,
                runner=missing_runner,
                sleep_fn=lambda _x: None,
            )
            self.assertEqual(len(strict_res), 1)
            self.assertFalse(strict_res[0]["passed"])
            self.assertFalse(strict_res[0]["nav_matched"])
            self.assertIsNone(strict_res[0]["screenshot_path"])
            self.assertIn("Drawer item not found", strict_res[0]["error"])

            # Even if strict_navigation=False, nav_matched=False must NEVER report passed=True
            non_strict_res = agent_emulator.execute_multi_screen_sweep_steps(
                serial="emulator-5554",
                avd_name="Pixel_8_Android_15",
                screenshots_dir=tmpdir,
                plan_steps=bad_step,
                runner=missing_runner,
                sleep_fn=lambda _x: None,
                strict_navigation=False,
            )
            self.assertEqual(len(non_strict_res), 1)
            self.assertFalse(non_strict_res[0]["nav_matched"])
            self.assertFalse(non_strict_res[0]["passed"])

            # Missing secondary CTA target must also fail closed
            cta_res = agent_emulator.execute_multi_screen_sweep_steps(
                serial="emulator-5554",
                avd_name="Pixel_8_Android_15",
                screenshots_dir=tmpdir,
                plan_steps=cta_missing_step,
                runner=missing_runner,
                sleep_fn=lambda _x: None,
            )
            self.assertEqual(len(cta_res), 1)
            self.assertFalse(cta_res[0]["passed"])
            self.assertFalse(cta_res[0]["nav_matched"])
            self.assertIn("Secondary navigation target not found", cta_res[0]["error"])

    @tst("TST-PRO-135.2")
    def test_pre_test_hygiene_and_night_mode_refuse_physical_phone_and_clear_emulator(self):
        with self.assertRaises(RuntimeError):
            agent_emulator.prepare_emulator_pre_test_hygiene(serial="66020DLCR002FL")
        with self.assertRaises(RuntimeError):
            agent_emulator.set_night_mode(serial="66020DLCR002FL", dark_mode=True)

        seen_cmds = []

        def hyg_runner(cmd, **_kwargs):
            seen_cmds.append(list(cmd))
            res = MagicMock()
            res.returncode = 0
            res.stderr = ""
            if "dumpsys" in cmd and "windows" in cmd:
                res.stdout = "Window #1: Application Not Responding: com.google.android.apps.nexuslauncher"
            elif "clear" in cmd:
                res.stdout = "Success"
            else:
                res.stdout = ""
            return res

        report = agent_emulator.prepare_emulator_pre_test_hygiene(
            serial="emulator-5554",
            runner=hyg_runner,
            sleep_fn=lambda _x: None,
        )
        self.assertTrue(report["cleared_app_data"])
        self.assertTrue(report["regranted_permissions"])
        self.assertIn("force_stop_nexuslauncher_and_dismiss_anr", report["dismissed_anr_actions"])
        flat = [" ".join(c) for c in seen_cmds]
        self.assertTrue(any("pm clear com.atrainingtracker.debug" in c for c in flat))
        self.assertTrue(any("force-stop com.google.android.apps.nexuslauncher" in c for c in flat))
        self.assertTrue(any("pm grant com.atrainingtracker.debug android.permission.ACCESS_FINE_LOCATION" in c for c in flat))

    @tst("TST-PRO-135.6")
    def test_inspect_api_26_30_coverage_detects_gap_vs_present_avd_and_images(self):
        self.assertEqual(agent_emulator.infer_avd_api_level("Pixel_3_Android_9"), 28)
        self.assertEqual(agent_emulator.infer_avd_api_level("Pixel_4_Android_11"), 30)
        self.assertEqual(agent_emulator.infer_avd_api_level("Pixel_8_Android_15"), 35)
        self.assertEqual(agent_emulator.infer_avd_api_level("Nexus_5X_API_26"), 26)

        with tempfile.TemporaryDirectory() as sdk_dir:
            for img in ("android-31", "android-35", "android-36"):
                os.makedirs(os.path.join(sdk_dir, "system-images", img), exist_ok=True)
            cov_missing = agent_emulator.inspect_api_26_30_coverage(
                available_avds=["Pixel_5_Android_12", "Pixel_8_Android_15"],
                sdk_root=sdk_dir,
            )
            self.assertEqual(cov_missing["status"], "ROBOLECTRIC_MATRIX_ONLY")
            self.assertFalse(cov_missing["has_api_26_30_avd"])
            self.assertEqual(cov_missing["robolectric_sdks"], [26, 28, 30, 31, 34])
            self.assertIn("Api26To30PermissionBoundaryMatrixTest", cov_missing["recommendation"])

            os.makedirs(os.path.join(sdk_dir, "system-images", "android-28"), exist_ok=True)
            cov_present = agent_emulator.inspect_api_26_30_coverage(
                available_avds=["Pixel_3_Android_9", "Pixel_8_Android_15"],
                sdk_root=sdk_dir,
            )
            self.assertEqual(cov_present["status"], "AVD_AND_ROBOLECTRIC_AVAILABLE")
            self.assertTrue(cov_present["has_api_26_30_avd"])
            self.assertEqual(cov_present["api_26_30_avds"], [{"avd": "Pixel_3_Android_9", "api": 28}])
            self.assertEqual(cov_present["api_26_30_system_images"], [28])

    @tst("TST-PRO-150.1")
    def test_shutdown_emulators_noop_kill_fallback_and_physical_guardrail(self):
        # 1. Refuses explicit physical phone serial
        with self.assertRaises(RuntimeError):
            agent_emulator.shutdown_emulators(serial="66020DLCR002FL")

        # 2. No-op when only physical device (or zero emulators) attached
        only_phys = [agent_emulator.AdbDevice("66020DLCR002FL", "device", False, "Pixel_10", "husky")]
        noop_cmds = []
        noop_res = agent_emulator.shutdown_emulators(
            devices_fn=lambda _adb: only_phys,
            runner=lambda cmd, **_kw: noop_cmds.append(cmd),
        )
        self.assertEqual("noop", noop_res["status"])
        self.assertEqual([], noop_res["stopped"])
        self.assertEqual(["66020DLCR002FL"], noop_res["skipped_physical"])
        self.assertEqual([], noop_cmds)

        # 3. Kills emulator-5554 cleanly via emu kill, and uses reboot -p fallback on emulator-5556, never touching physical
        attached_devs = [
            agent_emulator.AdbDevice("66020DLCR002FL", "device", False, "Pixel_10", "husky"),
            agent_emulator.AdbDevice("emulator-5554", "device", True, "sdk_gphone64_x86_64", "emu64xa"),
            agent_emulator.AdbDevice("emulator-5556", "device", True, "sdk_gphone64_x86_64", "emu64xa"),
        ]
        seen = []

        def fake_runner(cmd, **_kwargs):
            seen.append(list(cmd))
            res = MagicMock()
            if cmd[:4] == ["adb", "-s", "emulator-5556", "emu"]:
                res.returncode = 1
                res.stderr = "emu kill failed"
                res.stdout = ""
            else:
                res.returncode = 0
                res.stderr = ""
                res.stdout = "OK"
                if len(cmd) >= 3 and cmd[1] == "-s":
                    attached_devs[:] = [d for d in attached_devs if d.serial != cmd[2]]
            return res

        shut_res = agent_emulator.shutdown_emulators(
            devices_fn=lambda _adb: list(attached_devs),
            runner=fake_runner,
            sleep_fn=lambda _s: None,
        )
        self.assertEqual("ok", shut_res["status"])
        self.assertEqual(["emulator-5554", "emulator-5556"], shut_res["stopped"])
        self.assertEqual([], shut_res["still_attached"])
        self.assertEqual(["66020DLCR002FL"], shut_res["skipped_physical"])
        self.assertFalse(any("66020DLCR002FL" in c for c in seen))
        self.assertIn(["adb", "-s", "emulator-5554", "emu", "kill"], seen)
        self.assertIn(["adb", "-s", "emulator-5556", "emu", "kill"], seen)
        self.assertIn(["adb", "-s", "emulator-5556", "shell", "reboot", "-p"], seen)

        # 4. Graceful noop when adb unavailable
        unavail_res = agent_emulator.shutdown_emulators(
            devices_fn=lambda _adb: (_ for _ in ()).throw(RuntimeError("adb missing"))
        )
        self.assertEqual("noop_adb_unavailable", unavail_res["status"])

        # 5. CLI shutdown acquires lock and exits 0 cleanly on noop
        import io
        import json
        with tempfile.TemporaryDirectory() as tmp:
            lock_path = os.path.join(tmp, "emu.lock")
            stdout = io.StringIO()
            with patch("agent_emulator.get_adb_devices", return_value=[]), \
                 patch("sys.argv", ["agent_emulator.py", "shutdown", "--lock-file", lock_path, "--json"]), \
                 patch("sys.stdout", stdout):
                agent_emulator.main()
            payload = json.loads(stdout.getvalue())
            self.assertEqual("noop", payload["status"])
            self.assertTrue(os.path.exists(lock_path))

    def test_att_10517_sweep_png_optimization_caps_large_png(self):
        """ATT-10517 AC1: Sweep screenshot optimizer downscales/compresses oversized PNGs <= 250 KB."""
        from PIL import Image

        with tempfile.TemporaryDirectory() as tmp:
            shot = os.path.join(tmp, "Pixel_8_Android_15_stress_ja_drawer.png")
            im = Image.new("RGBA", (1080, 1440))
            px = im.load()
            for y in range(1440):
                for x in range(1080):
                    px[x, y] = ((x * 3 + y) % 256, (y * 5 + x // 4) % 256, ((x ^ y) * 2) % 256, 255)
            im.save(shot, format="PNG", compress_level=0)
            self.assertGreater(os.path.getsize(shot), 250 * 1024)

            agent_emulator._optimize_sweep_screenshot_png(shot)
            self.assertLessEqual(os.path.getsize(shot), 250 * 1024)
            with Image.open(shot) as out_im:
                self.assertLessEqual(out_im.width, 720)

    @tst("TST-PRO-150.1")
    def test_att_10499_shutdown_waits_for_adb_detach_and_respects_bounded_timeout(self):
        """ATT-10499 AC1: shutdown_emulators polls until stopped emulator-* disappears from adb devices, with bounded timeout."""
        # Case A: emulator-5554 transitions device -> offline -> detached across polls
        poll_snapshots = [
            [agent_emulator.AdbDevice("emulator-5554", "device", True, "Pixel", "sdk")],  # initial scan
            [agent_emulator.AdbDevice("emulator-5554", "device", True, "Pixel", "sdk")],  # poll 1 after emu kill
            [agent_emulator.AdbDevice("emulator-5554", "offline", True, "Pixel", "sdk")],  # poll 2 still offline
            [],  # poll 3 detached
        ]
        poll_idx = {"i": 0}
        sleeps = []

        def delayed_devices(_adb):
            idx = min(poll_idx["i"], len(poll_snapshots) - 1)
            poll_idx["i"] += 1
            return list(poll_snapshots[idx])

        def ok_kill(_cmd, **_kw):
            res = MagicMock()
            res.returncode = 0
            res.stdout = "OK"
            res.stderr = ""
            return res

        res_ok = agent_emulator.shutdown_emulators(
            devices_fn=delayed_devices,
            runner=ok_kill,
            sleep_fn=lambda s: sleeps.append(s),
            detach_timeout_sec=5.0,
            poll_interval_sec=0.25,
        )
        self.assertEqual("ok", res_ok["status"])
        self.assertEqual(["emulator-5554"], res_ok["stopped"])
        self.assertEqual([], res_ok["still_attached"])
        self.assertEqual([], res_ok["failed"])
        self.assertEqual(2, len(sleeps))

        # Case B: emulator-5554 never detaches -> bounded timeout stops polling and surfaces error
        stuck_devs = [agent_emulator.AdbDevice("emulator-5554", "device", True, "Pixel", "sdk")]
        stuck_sleeps = []
        res_timeout = agent_emulator.shutdown_emulators(
            devices_fn=lambda _adb: stuck_devs,
            runner=ok_kill,
            sleep_fn=lambda s: stuck_sleeps.append(s),
            detach_timeout_sec=1.0,
            poll_interval_sec=0.25,
        )
        self.assertEqual("error", res_timeout["status"])
        self.assertEqual([], res_timeout["stopped"])
        self.assertEqual(["emulator-5554"], res_timeout["still_attached"])
        self.assertEqual(1, len(res_timeout["failed"]))
        self.assertIn("detach", res_timeout["failed"][0]["error"])
        self.assertEqual(4, len(stuck_sleeps))

    @tst("TST-PRO-135.2")
    def test_att_10499_dismiss_system_anr_dialogs_tolerates_cold_boot_close_system_dialogs_timeout(self):
        """ATT-10499 AC2: Transient CLOSE_SYSTEM_DIALOGS timeout during cold boot does not abort pre-test hygiene."""
        cmds = []

        def cold_timeout_runner(cmd, **_kwargs):
            cmds.append(list(cmd))
            if any("CLOSE_SYSTEM_DIALOGS" in tok for tok in cmd):
                raise subprocess.TimeoutExpired(cmd=cmd, timeout=15)
            res = MagicMock()
            res.returncode = 0
            res.stderr = ""
            res.stdout = "Success" if "clear" in cmd else ""
            return res

        report = agent_emulator.prepare_emulator_pre_test_hygiene(
            serial="emulator-5554",
            runner=cold_timeout_runner,
            sleep_fn=lambda _x: None,
        )
        self.assertIn("close_system_dialogs_timeout", report["dismissed_anr_actions"])
        self.assertTrue(report["cleared_app_data"])
        flat = [" ".join(c) for c in cmds]
        self.assertTrue(any("dumpsys window windows" in c for c in flat))
        self.assertTrue(any("pm clear com.atrainingtracker.debug" in c for c in flat))

    @tst("TST-PRO-135.1")
    def test_att_10499_execute_multi_screen_sweep_steps_isolates_drawer_and_subscreen_state(self):
        """
        ATT-10499 AC3: Consecutive drawer & sub-screen steps must isolate navigation state via
        `am force-stop` + `am start -W -S` so neither open drawers nor pushed sub-screens leak.
        """
        cmds = []
        # Realistic Android state: `am start` WITHOUT `force-stop` or `-S` preserves drawer_open and screen!
        state = {"screen": "start", "drawer_open": False, "settings_expanded": False}

        def stateful_android_runner(cmd, **_kwargs):
            cmds.append(list(cmd))
            res = MagicMock()
            res.returncode = 0
            res.stderr = ""
            res.stdout = ""
            if "force-stop" in cmd or ("am" in cmd and "start" in cmd and "-S" in cmd):
                state["screen"] = "start"
                state["drawer_open"] = False
                state["settings_expanded"] = False
                if "start" in cmd:
                    res.stdout = "Status: ok\nComplete\n"
            elif "am" in cmd and "start" in cmd:
                # Without force-stop / -S, Android retains existing backstack/drawer state!
                res.stdout = "Status: ok\nComplete\n"
            elif "input" in cmd and "tap" in cmd:
                y = int(cmd[-1])
                if y == 120:
                    # Only hamburger on start toggles drawer; on morning_hrv Back arrow pops or stays non-drawer
                    if state["screen"] == "start":
                        state["drawer_open"] = not state["drawer_open"]
                    elif state["screen"] == "morning_hrv":
                        state["screen"] = "athlete_profile"
                elif state["drawer_open"]:
                    if y == 220:
                        state["screen"] = "workouts"
                        state["drawer_open"] = False
                    elif y == 460:
                        state["screen"] = "athlete_profile"
                        state["drawer_open"] = False
                elif state["screen"] == "athlete_profile" and y == 960:
                    state["screen"] = "morning_hrv"
            elif "input" in cmd and "swipe" in cmd and len(cmd) >= 8 and cmd[-5] == "20":
                # Edge swipe only opens drawer if on a root screen with drawer
                if state["screen"] == "start":
                    state["drawer_open"] = True
            elif "cat" in cmd:
                if state["drawer_open"]:
                    res.stdout = (
                        '<hierarchy rotation="0">'
                        '<node package="com.atrainingtracker.debug" text="Einheiten" bounds="[40,180][400,260]" />'
                        '<node package="com.atrainingtracker.debug" text="Workouts" bounds="[40,180][400,260]" />'
                        '<node package="com.atrainingtracker.debug" text="Fitness &amp; Physiologie" bounds="[40,420][400,500]" />'
                        '<node package="com.atrainingtracker.debug" text="Kondycja i fizjologia" bounds="[40,420][400,500]" />'
                        '<node package="com.atrainingtracker.debug" text="フィットネスと生理学" bounds="[40,420][400,500]" />'
                        "</hierarchy>"
                    )
                elif state["screen"] == "athlete_profile":
                    res.stdout = (
                        '<hierarchy rotation="0">'
                        '<node package="com.atrainingtracker.debug" text="Morgendliche HRV messen" bounds="[40,920][500,1000]" />'
                        '<node package="com.atrainingtracker.debug" text="Zmierz poranne HRV" bounds="[40,920][500,1000]" />'
                        '<node package="com.atrainingtracker.debug" text="朝のHRVを測定" bounds="[40,920][500,1000]" />'
                        "</hierarchy>"
                    )
                elif state["screen"] == "morning_hrv":
                    # Sub-screen shows Back arrow (no drawer items, no morning HRV CTA!)
                    res.stdout = (
                        '<hierarchy rotation="0">'
                        '<node package="com.atrainingtracker.debug" content-desc="Navigate up" bounds="[0,60][120,180]" />'
                        '<node package="com.atrainingtracker.debug" text="Morning HRV Check" bounds="[40,300][400,380]" />'
                        "</hierarchy>"
                    )
                else:
                    res.stdout = (
                        '<hierarchy rotation="0">'
                        '<node package="com.atrainingtracker.debug" content-desc="Open navigation drawer" bounds="[0,60][120,180]" />'
                        f'<node package="com.atrainingtracker.debug" text="{state["screen"]}" bounds="[40,300][400,380]" />'
                        "</hierarchy>"
                    )
            elif "screencap" in cmd:
                res.stdout = b"\x89PNG\r\n\x1a\nMOCKPNG"
            return res

        target_ids = {"drawer", "workouts_scrolled", "morning_hrv_scrolled", "dark_morning_hrv_scrolled"}
        steps = [
            s for s in agent_emulator.build_multi_screen_sweep_plan()
            if s["phase"] == "multi_screen_stress" and s["screen_id"] in target_ids
        ]
        self.assertGreaterEqual(len(steps), 7)

        with tempfile.TemporaryDirectory() as tmpdir:
            res = agent_emulator.execute_multi_screen_sweep_steps(
                serial="emulator-5554",
                avd_name="Pixel_8_Android_15",
                screenshots_dir=tmpdir,
                plan_steps=steps,
                runner=stateful_android_runner,
                sleep_fn=lambda _x: None,
            )
            self.assertEqual(len(res), len(steps))
            self.assertTrue(all(r["passed"] for r in res), res)
            self.assertTrue(all(r["nav_matched"] for r in res), res)

        force_stops = [c for c in cmds if "force-stop" in c and agent_emulator.DEFAULT_PACKAGE in c]
        am_starts = [c for c in cmds if "am" in c and "start" in c]
        self.assertEqual(len(force_stops), len(steps))
        self.assertEqual(len(am_starts), len(steps))
        self.assertTrue(all("-S" in c for c in am_starts))


class TestAtt10279EmulatorLockHardening(unittest.TestCase):
    """ATT-10279 / TST-PRO-181.1: PID-bound emulator lock re-entrancy, 0o600 mode, LOCK_UN guard & daemon env strip."""

    @tst("TST-PRO-181.1")
    def test_pid_bound_reentrancy_realpath_0600_and_default_path_scoping(self):
        import stat
        with tempfile.TemporaryDirectory() as tmpdir:
            real_lock = os.path.join(tmpdir, "emu_default.lock")
            link_lock = os.path.join(tmpdir, "emu_symlink.lock")
            custom_lock = os.path.join(tmpdir, "custom.lock")
            os.symlink(real_lock, link_lock)

            # Custom temp lock must NOT export ATT_EMULATOR_LOCK_* env vars and must use 0o600 mode
            with patch.dict(os.environ, {}, clear=False):
                for k in agent_emulator.LOCK_ENV_VARS_TO_STRIP:
                    os.environ.pop(k, None)
                with agent_emulator.emulator_session_lock(lock_path=custom_lock, timeout_sec=1.0):
                    self.assertNotIn("ATT_EMULATOR_LOCK_HELD", os.environ)
                    self.assertNotIn("ATT_EMULATOR_LOCK_OWNER_PID", os.environ)
                mode = stat.S_IMODE(os.stat(custom_lock).st_mode)
                self.assertEqual(mode, 0o600)

            # Hold real_lock in a separate process; bare ATT_EMULATOR_LOCK_HELD=1 or stale PID must NOT bypass flock
            holder_code = (
                "import fcntl, os, sys, time\n"
                "fd = os.open(sys.argv[1], os.O_CREAT | os.O_RDWR, 0o600)\n"
                "fcntl.flock(fd, fcntl.LOCK_EX)\n"
                "print('READY', flush=True)\n"
                "time.sleep(10)\n"
            )
            holder = subprocess.Popen(
                [sys.executable, "-c", holder_code, real_lock],
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                text=True,
            )
            try:
                self.assertEqual(holder.stdout.readline().strip(), "READY")
                with patch.object(agent_emulator, "DEFAULT_EMULATOR_LOCK", real_lock):
                    # Bare env var without owner PID must fail to bypass (TimeoutError)
                    with patch.dict(os.environ, {"ATT_EMULATOR_LOCK_HELD": "1"}, clear=False):
                        os.environ.pop("ATT_EMULATOR_LOCK_OWNER_PID", None)
                        with self.assertRaises(TimeoutError):
                            with agent_emulator.emulator_session_lock(lock_path=link_lock, timeout_sec=0.12, poll_interval_sec=0.04):
                                pass
                    # Stale/unrelated PID must fail to bypass (TimeoutError)
                    with patch.dict(
                        os.environ,
                        {"ATT_EMULATOR_LOCK_HELD": "1", "ATT_EMULATOR_LOCK_OWNER_PID": "999999"},
                        clear=False,
                    ):
                        with self.assertRaises(TimeoutError):
                            with agent_emulator.emulator_session_lock(lock_path=link_lock, timeout_sec=0.12, poll_interval_sec=0.04):
                                pass
                    # Same PID + symlink realpath match IS re-entrant
                    with patch.dict(
                        os.environ,
                        {
                            "ATT_EMULATOR_LOCK_HELD": "1",
                            "ATT_EMULATOR_LOCK_OWNER_PID": str(os.getpid()),
                            "ATT_EMULATOR_LOCK_PATH": real_lock,
                        },
                        clear=False,
                    ):
                        entered = False
                        with agent_emulator.emulator_session_lock(lock_path=link_lock, timeout_sec=0.12):
                            entered = True
                        self.assertTrue(entered)
            finally:
                holder.terminate()
                holder.wait(timeout=5)
                holder.stdout.close()
                holder.stderr.close()

    @tst("TST-PRO-181.1")
    def test_failed_acquisition_skips_lock_un_and_detached_popen_strips_lock_env(self):
        import errno
        import fcntl
        with tempfile.TemporaryDirectory() as tmpdir:
            lock_path = os.path.join(tmpdir, "emu_fail.lock")
            flock_ops = []

            def fake_flock(_fd, op):
                flock_ops.append(op)
                if op & fcntl.LOCK_EX:
                    raise BlockingIOError(errno.EAGAIN, "busy")

            with patch("agent_emulator.fcntl.flock", side_effect=fake_flock):
                with self.assertRaises(TimeoutError):
                    with agent_emulator.emulator_session_lock(
                        lock_path=lock_path,
                        timeout_sec=0.06,
                        poll_interval_sec=0.02,
                        telemetry_path=os.path.join(tmpdir, "tel.jsonl"),
                    ):
                        pass
            self.assertNotIn(fcntl.LOCK_UN, flock_ops)

        # Verify sanitized_daemon_env and ensure_emulator Popen strip ATT_*_LOCK_* env vars
        dirty_env = {
            "PATH": "/usr/bin",
            "ATT_EMULATOR_LOCK_HELD": "1",
            "ATT_EMULATOR_LOCK_OWNER_PID": "1234",
            "ATT_EMULATOR_LOCK_PATH": "/tmp/att_emulator.lock",
            "ATT_SPRINT_LOCK_HELD": "1",
            "ATT_SPRINT_LOCK_OWNER_PID": "5678",
            "ATT_SPRINT_LOCK_PATH": "/tmp/att_build_merge.lock",
        }
        cleaned = agent_emulator.sanitized_daemon_env(dirty_env)
        for k in agent_emulator.LOCK_ENV_VARS_TO_STRIP:
            self.assertNotIn(k, cleaned)
        self.assertEqual(cleaned["PATH"], "/usr/bin")

        with patch.dict(os.environ, dirty_env, clear=False), \
             patch("agent_emulator.get_adb_devices", side_effect=[[], [agent_emulator.AdbDevice("emulator-5554", "device", True, "Pixel", "sdk")]]), \
             patch("agent_emulator.find_emulator_binary", return_value="/mock/emulator"), \
             patch("agent_emulator.get_available_avds", return_value=["Pixel_8_Android_15"]), \
             patch("agent_emulator.is_boot_completed", return_value=True), \
             patch("agent_emulator.tune_emulator_settings"), \
             patch("agent_emulator.subprocess.Popen") as mock_popen:
            serial = agent_emulator.ensure_emulator(seed=False, timeout_sec=5)
        self.assertEqual(serial, "emulator-5554")
        popen_env = mock_popen.call_args.kwargs.get("env") or {}
        for k in agent_emulator.LOCK_ENV_VARS_TO_STRIP:
            self.assertNotIn(k, popen_env)

    @tst("TST-PRO-192.2")
    def test_att_10407_agent_emulator_resolves_tools_auto_gate_from_device_testing(self):
        """ATT-10407 / TST-PRO-192.2: Relocated device_testing/agent_emulator.py resolves ../tools/auto_gate.py cleanly."""
        expected = os.path.join(REPO_ROOT, "tools", "auto_gate.py")
        self.assertTrue(os.path.isfile(expected))
        with tempfile.NamedTemporaryFile(suffix=".png") as tmp_png:
            tmp_png.write(b"\x89PNG" + b"\x00" * 600)
            tmp_png.flush()
            with patch("agent_emulator.subprocess.run") as mock_run:
                agent_emulator._optimize_sweep_screenshot_png(tmp_png.name)
            mock_run.assert_called_once()
            cmd = mock_run.call_args[0][0]
            self.assertEqual(os.path.abspath(cmd[1]), os.path.abspath(expected))
            self.assertEqual(cmd[2:], ["--optimize-png", tmp_png.name])


if __name__ == "__main__":
    unittest.main()
